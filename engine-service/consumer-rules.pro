# R8 rules for the app's release build (consumerProguardFiles in build.gradle.kts): what Qt and the engine reach by
# name, which R8 cannot see. CI's emulator smoke test runs the minified build to check them (docs/ptb.md).

# Qt's Java side (Qt6Android*.jar, staged by scripts/build-apk.sh). Qt's C++ finds these classes, their methods and
# fields by name through JNI and registers its native methods on them, and Qt ships no R8 rules of its own; so all
# of it is kept as it is, which costs a few hundred KB of dex.
-keep class org.qtproject.qt.** { *; }
-keep interface org.qtproject.qt.** { *; }

# Implemented in libengine (native/enginehost/AndroidServiceSetup.cpp), each bound by its JNI name: nativeServiceReady
# and nativeSave
-keep class org.mudlet.android.engine.EngineNative {
    native <methods>;
}

# Called from C++ (native/enginehost/AndroidNotifier.cpp) with QJniObject::callStaticMethod, by class, name and
# signature
-keep class org.mudlet.android.engine.EngineNotifications {
    public static void postTell(android.content.Context, java.lang.String, java.lang.String, java.lang.String, long);
    public static void showProfiles(android.content.Context, java.lang.String[], java.lang.String[]);
    public static void appState(android.content.Context, boolean);
    public static void gameText(android.content.Context, java.lang.String, long, java.lang.String, boolean);
    public static void gameClosed(android.content.Context, java.lang.String);
}

# Implemented in libmudletrtc (native/rtc/MudletRtc.cpp), the UI process's WebRTC, each bound by its JNI name
-keep class org.mudlet.android.protocol.NativeRtc {
    native <methods>;
}

# Called from C++ (native/rtc/MudletRtc.cpp) by name and signature on the object the app gave it, on libdatachannel's
# threads; the implementations' names too, as the call finds the method on the object's own class
-keep interface org.mudlet.android.protocol.PeerEvents { *; }
-keep interface org.mudlet.android.protocol.SocketEvents { *; }
-keepclassmembers class * implements org.mudlet.android.protocol.PeerEvents {
    public void onGathered(java.lang.String);
    public void onOpen();
    public void onMessage(java.lang.String);
    public void onClosed();
    public void onDisconnected(boolean);
}
-keepclassmembers class * implements org.mudlet.android.protocol.SocketEvents {
    public void onOpen();
    public void onMessage(java.lang.String);
    public void onClosed();
    public void onError(java.lang.String);
}
