# Termux terminal-emulator calls into JNI by name.
-keep class com.termux.terminal.JNI { *; }
# commons-compress optional codecs we do not ship.
-dontwarn org.brotli.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
