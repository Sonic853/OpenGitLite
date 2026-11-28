# Preserve class and member names while R8 shrinks and optimizes the code.
-dontobfuscate

# JGit resolves each bundle by class name, then sets public fields by property key.
-keep class * extends org.eclipse.jgit.nls.TranslationBundle {
    <init>();
    public java.lang.String *;
}

# JSch selects implementations by fully qualified class names in its SSH configuration.
-keep,allowoptimization class com.jcraft.jsch.** { *; }

# These providers are named in META-INF/services.
-keep,allowoptimization class org.eclipse.jgit.transport.ssh.jsch.JschConfigSessionFactory { public <init>(); }
-keep,allowoptimization interface coil3.util.FetcherServiceLoaderTarget { *; }
-keep,allowoptimization class coil3.network.okhttp.internal.OkHttpNetworkFetcherServiceLoaderTarget { *; }

# Optional desktop paths: JGit's PID lock (skipped on Android), JMX and Kerberos;
# JSch's Pageant/Unix socket agents, Kerberos and optional Log4j logger.
-dontwarn java.lang.ProcessHandle
-dontwarn java.lang.management.ManagementFactory
-dontwarn javax.management.*
-dontwarn org.ietf.jgss.*
-dontwarn com.sun.jna.Memory
-dontwarn com.sun.jna.Pointer
-dontwarn com.sun.jna.platform.win32.**
-dontwarn org.newsclub.net.unix.AFUNIX*
-dontwarn org.apache.logging.log4j.Level
-dontwarn org.apache.logging.log4j.LogManager
-dontwarn org.apache.logging.log4j.Logger
