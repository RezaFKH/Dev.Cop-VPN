use std::os::fd::AsRawFd;

use tokio::net::UnixDatagram;

use super::TunDevice;

#[tokio::test]
async fn duplicate_reads_and_writes_whole_packets_without_blocking() {
    let (left, right) = UnixDatagram::pair().expect("socket pair");
    let tun = TunDevice::duplicate(left.as_raw_fd()).expect("duplicate fd");

    right
        .send(b"outbound-ip-packet")
        .await
        .expect("send test packet");
    let mut packet = [0u8; 128];
    let n = tun.read_packet(&mut packet).await.expect("read TUN packet");
    assert_eq!(&packet[..n], b"outbound-ip-packet");

    tun.write_packet(b"inbound-ip-packet")
        .await
        .expect("write TUN packet");
    let n = right.recv(&mut packet).await.expect("receive test packet");
    assert_eq!(&packet[..n], b"inbound-ip-packet");
}
