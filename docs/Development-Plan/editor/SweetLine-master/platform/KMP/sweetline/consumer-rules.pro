-keep class com.qiplat.sweetline.** {
    public *;
    protected *;
}
-keepclasseswithmembernames,includedescriptorclasses class com.qiplat.sweetline.** {
    native <methods>;
}
-keep class com.qiplat.sweetline.SyntaxCompileError {
    public <init>(int, java.lang.String);
}
-keep class * implements com.qiplat.sweetline.LineSource {
    public int lineCount();
    public java.lang.String readLine(int);
}
