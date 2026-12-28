# Keep IPC and persisted runtime contract models stable for Android consumers.
-keepclassmembers class com.zerostudio.idea.terminal.runtime.** {
    public <init>(...);
}
