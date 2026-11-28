//! Android VPN TUN packet adapter for the MASQUE data plane.
//!
//! The descriptor is duplicated, then driven with nonblocking I/O through `AsyncFd` so that
//! cancellation never leaves a worker blocked in a TUN read. The original descriptor remains
//! owned by `VpnService`.

use std::io;
use std::os::fd::{AsRawFd, FromRawFd, OwnedFd, RawFd};
use std::sync::Arc;

use tokio::io::unix::AsyncFd;
use tokio::sync::mpsc;

use crate::error::{AetherError, Result};

const MAX_IP_PACKET: usize = 65_575;

struct AbortOnDrop(tokio::task::AbortHandle);

impl Drop for AbortOnDrop {
    fn drop(&mut self) {
        self.0.abort();
    }
}

#[derive(Clone)]
pub struct TunDevice {
    fd: Arc<AsyncFd<OwnedFd>>,
}

impl TunDevice {
    /// Duplicate a VPN-service descriptor and make the duplicate nonblocking. `dup` shares file
    /// status flags with the original descriptor; callers must not perform I/O on the original.
    pub fn duplicate(fd: RawFd) -> Result<Self> {
        if fd < 0 {
            return Err(AetherError::Other("invalid TUN descriptor".into()));
        }
        // SAFETY: `dup` only reads the integer descriptor and returns a new owned descriptor.
        let duplicated = unsafe { libc::dup(fd) };
        if duplicated < 0 {
            return Err(AetherError::Io(io::Error::last_os_error()));
        }
        // SAFETY: `dup` returned a fresh descriptor now owned by this `OwnedFd`.
        let owned = unsafe { OwnedFd::from_raw_fd(duplicated) };
        // SAFETY: fcntl is called with a valid descriptor returned by dup.
        let flags = unsafe { libc::fcntl(owned.as_raw_fd(), libc::F_GETFL) };
        if flags < 0 {
            return Err(AetherError::Io(io::Error::last_os_error()));
        }
        // SAFETY: same valid descriptor; set O_NONBLOCK so AsyncFd can safely poll it.
        if unsafe { libc::fcntl(owned.as_raw_fd(), libc::F_SETFL, flags | libc::O_NONBLOCK) } < 0 {
            return Err(AetherError::Io(io::Error::last_os_error()));
        }
        let fd = AsyncFd::new(owned).map_err(AetherError::Io)?;
        Ok(Self { fd: Arc::new(fd) })
    }

    async fn read_packet(&self, buffer: &mut [u8]) -> io::Result<usize> {
        loop {
            let mut ready = self.fd.readable().await?;
            match ready.try_io(|inner| {
                // SAFETY: the buffer is writable for `buffer.len()` bytes and the descriptor is
                // owned by `self.fd` for the duration of this call.
                let n = unsafe {
                    libc::read(
                        inner.get_ref().as_raw_fd(),
                        buffer.as_mut_ptr().cast(),
                        buffer.len(),
                    )
                };
                if n < 0 {
                    Err(io::Error::last_os_error())
                } else {
                    Ok(n as usize)
                }
            }) {
                Ok(result) => return result,
                Err(_would_block) => continue,
            }
        }
    }

    async fn write_packet(&self, packet: &[u8]) -> io::Result<()> {
        loop {
            let mut ready = self.fd.writable().await?;
            match ready.try_io(|inner| {
                // SAFETY: `packet` remains alive and readable for the duration of this call.
                let n = unsafe {
                    libc::write(
                        inner.get_ref().as_raw_fd(),
                        packet.as_ptr().cast(),
                        packet.len(),
                    )
                };
                if n < 0 {
                    Err(io::Error::last_os_error())
                } else if n as usize != packet.len() {
                    Err(io::Error::new(
                        io::ErrorKind::WriteZero,
                        "short write to TUN interface",
                    ))
                } else {
                    Ok(())
                }
            }) {
                Ok(result) => return result,
                Err(_would_block) => continue,
            }
        }
    }
}

/// Forward raw IP packets between the Android TUN and Aether's CONNECT-IP channels.
/// Dropping this future aborts both packet pumps; no blocking system call survives cancellation.
pub async fn pump(
    tun: TunDevice,
    outbound: mpsc::Sender<Vec<u8>>,
    mut inbound: mpsc::Receiver<Vec<u8>>,
) -> Result<()> {
    let read_tun = {
        let tun = tun.clone();
        tokio::spawn(async move {
            let mut buffer = vec![0u8; MAX_IP_PACKET];
            loop {
                let n = tun
                    .read_packet(&mut buffer)
                    .await
                    .map_err(AetherError::Io)?;
                if n == 0 {
                    return Err(AetherError::Other("TUN returned an empty packet".into()));
                }
                outbound
                    .send(buffer[..n].to_vec())
                    .await
                    .map_err(|_| AetherError::Other("MASQUE outbound channel closed".into()))?;
                crate::stats::add_up(n);
            }
            #[allow(unreachable_code)]
            Ok::<(), AetherError>(())
        })
    };

    let write_tun = {
        let tun = tun.clone();
        tokio::spawn(async move {
            while let Some(packet) = inbound.recv().await {
                if packet.is_empty() || packet.len() > MAX_IP_PACKET {
                    continue;
                }
                let packet_len = packet.len();
                tun.write_packet(&packet).await.map_err(AetherError::Io)?;
                crate::stats::add_down(packet_len);
            }
            Err::<(), AetherError>(AetherError::Other("MASQUE inbound channel closed".into()))
        })
    };

    let _read_guard = AbortOnDrop(read_tun.abort_handle());
    let _write_guard = AbortOnDrop(write_tun.abort_handle());
    tokio::pin!(read_tun);
    tokio::pin!(write_tun);
    tokio::select! {
        result = &mut read_tun => {
            result.map_err(|error| {
                AetherError::Other(format!("TUN reader task failed: {error}"))
            })?
        },
        result = &mut write_tun => {
            result.map_err(|error| {
                AetherError::Other(format!("TUN writer task failed: {error}"))
            })?
        },
    }
}

#[cfg(test)]
#[path = "tun_tests.rs"]
mod tests;
