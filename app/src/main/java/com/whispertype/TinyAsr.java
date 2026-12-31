package com.whispertype;
public final class TinyAsr {
    private TinyAsr() {}
    public static void loadLibrary() { System.loadLibrary("tinyasr_jni"); }
    public static native int nativeVersion();
    public static native long nativeLoadPaths(String model, String vad, int threads);
    public static native void nativeFree(long model);
    public static native int nativeChunkMs(long model);
    public static native long nativeSessionNew(long model, String langs, String startLang, int beam);
    public static native String nativeSessionPush(long session, float[] pcm, int n);
    public static native String nativeSessionFinish(long session);
    public static native void nativeSessionFree(long session);
    public static native long nativeFileNew(long model, float[] pcm, int n, String langs, int beam);
    public static native String nativeFileNext(long file);
    public static native void nativeFileFree(long file);
}
