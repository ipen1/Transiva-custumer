# JNI looks up WebRTC classes, fields and callbacks by exact Java names.
-keep class org.webrtc.** { *; }
-keep class * implements org.webrtc.PeerConnection$Observer { *; }
-keep class * implements org.webrtc.SdpObserver { *; }
-keep class * implements org.webrtc.VideoSink { *; }
# Preserve the media session and its nested callbacks after the previous release crash.
-keep class com.transiva.app.WebRtcSessionEngine { *; }
-keep class com.transiva.app.WebRtcSessionEngine$* { *; }
-keep class com.transiva.app.WebRtcCallForegroundService { *; }
-keep class com.transiva.app.TransivaCallUiActivity { *; }
-keep class com.transiva.app.TransivaCallUiActivity$* { *; }
# Dashboard uses Class.forName for the balance-history screen.
-keep class com.transiva.app.CustomerBalanceHistoryActivity { *; }
# Lifecycle ownership and screen-name diagnostics use the application package/name.
-keeppackagenames com.transiva.app
-keepnames class * extends android.app.Activity
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,SourceFile,LineNumberTable
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
    native <methods>;
}
# Firebase and other SDKs supply their own consumer rules. Avoid blanket SDK keeps.

# The separate instrumentation APK calls this shared class by its original ABI.
# Without this rule R8 removes/renames Trace in the app, while AGP excludes the
# duplicate dependency from the test APK. AndroidJUnitRunner then crashes before
# running any test (run #680: NoClassDefFoundError androidx.tracing.Trace).
# Retain its methods too: a name-only keep still allows forceEnableAppTracing()
# and the trace-section entry points used by the runner to be removed/inlined.
-keep class androidx.tracing.Trace { *; }
# AndroidX Test's ListFuture calls this shared static entry point too. R8 can
# inline every app call and remove its holder, leaving the test APK unlinked.
-keep class androidx.concurrent.futures.CallbackToFutureAdapter { *; }

# Separate release instrumentation also calls Kotlin multifile facades. R8
# cannot infer those calls from app code, and AGP removes duplicate stdlib
# classes from the test APK. Keep only the shared entry-point families verified
# by tools/reliability/verify_release_runner.py, not the entire Kotlin runtime.
# A facade's static methods can be inherited from its __ implementation class.
-keep class kotlin.Lazy { *; }
-keep class kotlin.LazyKt** { *; }
-keep class kotlin.Result { *; }
-keep class kotlin.ResultKt { *; }
-keep class kotlin.coroutines.ContinuationKt { *; }
-keep class kotlin.coroutines.Continuation { *; }
-keep class kotlin.coroutines.jvm.internal.ContinuationImpl { *; }
-keep class kotlin.coroutines.jvm.internal.SuspendLambda { *; }
-keep class kotlin.coroutines.intrinsics.IntrinsicsKt** { *; }
-keep class kotlin.coroutines.jvm.internal.DebugProbesKt { *; }
-keep class kotlin.jvm.internal.FunctionReferenceImpl { *; }
-keep class kotlin.jvm.internal.StringCompanionObject { *; }
-keep class kotlin.jvm.internal.Intrinsics { *; }
-keep class kotlin.jvm.internal.Lambda { *; }
-keep class kotlin.jvm.internal.Ref$ObjectRef { *; }
-keep class kotlin.io.CloseableKt { *; }
-keep class kotlin.time.DurationKt { *; }
# Instrumentation's coroutine helpers use these shared APIs as well. Preserve
# constructor parameter order and dispatcher accessors across the APK boundary.
-keep class kotlinx.coroutines.Dispatchers { *; }
# V9.1.2 / build #1656: the separately compiled instrumentation APK still
# invokes CancellableContinuation.resume(Object, Function1). Keeping only
# CancellableContinuationImpl is insufficient: R8 can remove/rename the
# interface declaration while preserving the implementation. Preserve both
# the interface ABI (including the legacy callback overload) and its bridges.
-keep interface kotlinx.coroutines.CancellableContinuation { *; }
-keep class kotlinx.coroutines.CancellableContinuation$DefaultImpls { *; }
-keep class kotlinx.coroutines.CancellableContinuationImpl { *; }
-keep class kotlinx.coroutines.BuildersKt** { *; }
-keep class kotlinx.coroutines.ExecutorsKt { *; }
-keep class kotlinx.coroutines.Job$DefaultImpls { *; }
-keep class kotlinx.coroutines.TimeoutKt { *; }
# The paired-device test registers its receiver using this public overload.
# Other ContextCompat methods remain eligible for shrinking/optimization.
-keep class androidx.core.content.ContextCompat {
    public static android.content.Intent registerReceiver(...);
}

-keep class com.transiva.app.WebRtcNativeRuntime { *; }

# WebRTC 144 also calls these classes directly from libjingle_peerconnection_so.so.
# Keeping org.webrtc alone does not protect JNI_OnLoad's org/jni_zero/JniInit lookup.
-keep class org.jni_zero.** { *; }
-keepclasseswithmembers,includedescriptorclasses class * {
    @org.jni_zero.CalledByNative <methods>;
}
-keepclasseswithmembers,includedescriptorclasses class * {
    @org.jni_zero.CalledByNativeUnchecked <methods>;
}
-keepclasseswithmembers,includedescriptorclasses class * {
    @org.jni_zero.AccessedByNative <fields>;
}

# IncomingCallNotificationTest is packaged in a separate release test APK.
# Preserve the class and member ABI it calls in the minified target app.
# Otherwise R8 can inline/rename this holder while the test DEX still refers
# to com.transiva.app.IncomingCallNotifier.channels/build by their Java names.
-keep class com.transiva.app.IncomingCallNotifier { *; }

# V9.1.4 / build #1664: Firebase discovers registrars listed in manifest
# metadata by Class.forName + getDeclaredConstructor(). Preserve the name,
# no-arg constructor and interface dispatch. Never suppress missing Firebase
# in the release smoke test: Crashlytics and Messaging must still initialize.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
    public java.util.List getComponents();
}
-keep class com.google.firebase.crashlytics.CrashlyticsRegistrar { *; }
-keep class com.google.firebase.components.ComponentDiscoveryService { <init>(); }

# V9.1.3 / build #1660: AGP 9 strict R8 no longer implicitly retains
# a no-argument constructor for class-only keep rules. Room computes the
# generated implementation name and creates it reflectively during Startup.
# Keep explicit constructors and names, not all of Room/WorkManager.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class androidx.work.impl.WorkDatabase { *; }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
# Startup, workers and input mergers are also constructed by name.
-keep class * implements androidx.startup.Initializer { public <init>(); }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.InputMerger { public <init>(); }

# WorkManager creates this worker reflectively after process restart.
-keep class com.transiva.app.FcmRegistrationWorker { public <init>(android.content.Context, androidx.work.WorkerParameters); }

-keep class com.transiva.app.CallDeliveryReceiptWorker { public <init>(android.content.Context, androidx.work.WorkerParameters); }

# ReleaseEdgeToEdgeTest invokes this API from the separate instrumentation APK.
# Keep this narrow ABI so the floating-dialog regression can run after R8.
-keep class com.transiva.app.CustomerWindowPolicy {
    public static void install(android.view.Window);
}

# ReleaseEdgeToEdgeTest measures the real Trans Simpel panel from the test APK.
-keep class com.transiva.app.TransSimpelRoutePanel {
    <init>(android.app.Activity, java.lang.String);
    android.view.View view();
    android.widget.LinearLayout createLayout();
    void close();
}

# The release instrumentation APK constructs the real card to check its height.
-keep class com.transiva.app.TransSimpelDriverCard {
    <init>(android.content.Context, org.json.JSONObject, java.lang.Runnable);
}

# FoodCartStoreTest calls these members from the separate release test APK.
-keep class com.transiva.app.FoodCartStore {
    <init>(android.content.Context, int);
    com.transiva.app.FoodCartStore$Cart get(int);
    java.util.List all();
    boolean save(com.transiva.app.FoodCartStore$Cart);
    static boolean matchesDraft(android.content.SharedPreferences, java.lang.String, org.json.JSONObject);
    static void consume(android.content.SharedPreferences, android.content.SharedPreferences$Editor, java.lang.String, org.json.JSONObject);
}
-keep class com.transiva.app.FoodCartStore$Cart {
    java.util.List items;
    java.lang.String name;
    int quantity();
}
-keep class com.transiva.app.FoodCartStore$CartItem {
    <init>();
    java.lang.String lineId;
    int id;
    int qty;
    java.lang.String name;
    java.lang.String optionText;
    org.json.JSONArray selectedOptions;
    double price;
}

# E2eeChatRegressionTest runs from the separate minified release test APK.
# Preserve its exact calls and the callback/key types present in their signatures.
-keep,includedescriptorclasses class com.transiva.app.E2eeTyping {
    <init>(android.widget.LinearLayout, android.widget.ScrollView, android.widget.EditText, com.transiva.app.E2eeTyping$Value, com.transiva.app.E2eeTyping$Value, com.transiva.app.E2eeTyping$Value);
}
-keep interface com.transiva.app.E2eeTyping$Value {
    java.lang.Object get();
}
-keep class com.transiva.app.E2eeChatControls {
    static java.lang.String label(org.json.JSONObject, boolean, boolean, boolean, boolean, boolean);
}
-keep,includedescriptorclasses class com.transiva.app.E2eeProtocol {
    static com.google.crypto.tink.KeysetHandle newEncryptionKey();
    static byte[] encodeKey(com.google.crypto.tink.KeysetHandle);
    static java.lang.String b64(byte[]);
    static byte[] unb64(java.lang.String);
    static java.lang.String fingerprint(org.json.JSONObject);
    static org.json.JSONObject seal(org.json.JSONObject, org.json.JSONObject, java.security.PrivateKey, byte[]);
    static byte[] open(org.json.JSONObject, org.json.JSONObject, com.google.crypto.tink.KeysetHandle);
}
-keep class com.google.crypto.tink.KeysetHandle {
    public com.google.crypto.tink.KeysetHandle getPublicKeysetHandle();
}


# Smart Secure Identity V10.0: separate release AndroidTest calls these exact
# entry points across the APK boundary. Keep only the tested ABI, not all E2EE.
-keep class com.transiva.app.E2eeRecovery {
    static android.app.AlertDialog transferDialog(android.app.Activity, java.lang.Runnable, java.lang.Runnable);
}
-keep class com.transiva.app.E2eeLocalStore {
    <init>(android.content.Context, java.lang.String);
    org.json.JSONObject identity;
    boolean adoptRegisteredIdentity(org.json.JSONObject);
    boolean save(java.lang.String, java.lang.String, java.lang.String, org.json.JSONObject, org.json.JSONObject);
    void confirm(java.lang.String, org.json.JSONObject);
    org.json.JSONObject pin(java.lang.String);
    java.util.List messages(java.lang.String, int);
    public void close();
}
