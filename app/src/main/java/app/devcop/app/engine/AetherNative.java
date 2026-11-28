package app.devcop.app.engine;

import android.net.VpnService;

/** Thin JNI boundary for the Aether Rust core. Keep this class and native names stable. */
public final class AetherNative {
    static {
        System.loadLibrary("devcop_aether_android");
    }

    private AetherNative() { }

    public static native boolean nativeAttach(VpnService vpnService);
    public static native void nativeDetach();
    public static native String nativeVersion();
    public static native String nativeIdentityOpen(String payload);
    public static native String nativeJobPoll(long jobId);
    public static native String nativeJobCancel(long jobId);
    public static native String nativeJobFree(long jobId);
    public static native String nativeIdentityFree(long identityId);
    public static native String nativeScanStart(long identityId, String payload);
    public static native String nativeVerifyStart(long identityId, String payload);
    public static native String nativeTunStart(long identityId, String payload, int tunFd);
}
