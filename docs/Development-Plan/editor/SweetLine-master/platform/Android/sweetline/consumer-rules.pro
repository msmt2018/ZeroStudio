-keep class com.qiplat.sweetline.** {
    public *;
    protected *;
}
-keepclasseswithmembernames,includedescriptorclasses class com.qiplat.sweetline.** {
    native <methods>;
}
-keep class * implements com.qiplat.sweetline.LineSource {
    public int lineCount();
    public java.lang.String readLine(int);
}

-dontwarn org.jetbrains.annotations.NotNull
-dontwarn org.jetbrains.annotations.Nullable
