# ============================================================================
# android-tree-sitter ProGuard/R8 Consumer Rules
# ============================================================================
# These rules are automatically applied to consumers of this library.
# JNI native code directly accesses Java fields by name, so they must not be renamed.

# Keep all tree-sitter classes and their members
-keep class com.zerostudio.idea.treesitter.** { *; }

# Keep all native methods
-keepclasseswithmembernames class com.zerostudio.idea.treesitter.** {
    native <methods>;
}

# TSNode - JNI directly accesses these fields by name
-keepclassmembers class com.zerostudio.idea.treesitter.TSNode {
    protected int context0;
    protected int context1;
    protected int context2;
    protected int context3;
    protected long id;
    protected long tree;
    protected com.zerostudio.idea.treesitter.TSTree mTree;
}

# TSNode$Native - inner class with native methods
-keep class com.zerostudio.idea.treesitter.TSNode$Native { *; }

# TSNativeObject - base class for native objects
-keepclassmembers class com.zerostudio.idea.treesitter.TSNativeObject {
    protected final java.util.concurrent.atomic.AtomicLong pointer;
}

# TSTree - JNI accesses pointer field
-keepclassmembers class com.zerostudio.idea.treesitter.TSTree {
    <fields>;
}

# TSParser - JNI accesses pointer field
-keepclassmembers class com.zerostudio.idea.treesitter.TSParser {
    <fields>;
}

# TSQuery - JNI accesses pointer field
-keepclassmembers class com.zerostudio.idea.treesitter.TSQuery {
    <fields>;
}

# TSQueryCursor - JNI accesses pointer field
-keepclassmembers class com.zerostudio.idea.treesitter.TSQueryCursor {
    <fields>;
}

# TSLanguage - JNI accesses pointer field
-keepclassmembers class com.zerostudio.idea.treesitter.TSLanguage {
    <fields>;
}

# TSTreeCursor - JNI accesses fields
-keepclassmembers class com.zerostudio.idea.treesitter.TSTreeCursor {
    <fields>;
}

# Keep all inner Native classes (they contain JNI method declarations)
-keep class com.zerostudio.idea.treesitter.**$Native { *; }

# Keep factory classes used by reflection
-keep class com.zerostudio.idea.treesitter.DefaultObjectFactory { *; }
-keep class com.zerostudio.idea.treesitter.internal.NativeObjectFactory { *; }
-keep class com.zerostudio.idea.treesitter.util.TSObjectFactoryProvider { *; }

# Keep data classes that may be created by JNI
-keep class com.zerostudio.idea.treesitter.TSPoint { *; }
-keep class com.zerostudio.idea.treesitter.TSRange { *; }
-keep class com.zerostudio.idea.treesitter.TSInputEdit { *; }
-keep class com.zerostudio.idea.treesitter.TSQueryCapture { *; }
-keep class com.zerostudio.idea.treesitter.TSQueryMatch { *; }
-keep class com.zerostudio.idea.treesitter.TSQueryPredicateStep { *; }

# Keep enums
-keepclassmembers enum com.zerostudio.idea.treesitter.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Don't warn about missing classes
-dontwarn com.zerostudio.idea.treesitter.**
