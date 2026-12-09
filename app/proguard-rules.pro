# Room 2.6 (via WorkManager 2.10) loads this generated database by reflection during
# AndroidX Startup. Its consumer rule keeps the class, but not the no-arg constructor
# under R8 full mode. Keep that entry point so release builds can start WorkManager.
-keep class androidx.work.impl.WorkDatabase_Impl {
    public <init>();
}

# Jakarta Mail instantiates TLS stores through Provider metadata and reflection.
# ServiceLoader preserves the Provider objects, but not these Store constructors.
-keep class org.eclipse.angus.mail.imap.IMAPSSLStore {
    public <init>(jakarta.mail.Session, jakarta.mail.URLName);
}
-keep class org.eclipse.angus.mail.gimap.GmailSSLStore {
    public <init>(jakarta.mail.Session, jakarta.mail.URLName);
}

# MIME body handlers are named in META-INF/mailcap, including multipart alerts.
-keep class org.eclipse.angus.mail.handlers.text_* {
    public <init>();
}
-keep class org.eclipse.angus.mail.handlers.multipart_mixed {
    public <init>();
}
-keep class org.eclipse.angus.mail.handlers.message_rfc822 {
    public <init>();
}

# Optional Java SASL APIs are absent on Android. The connector explicitly disables
# SASL and uses Angus's built-in password authentication over verified TLS.
-dontwarn javax.security.sasl.**
-dontwarn javax.security.auth.callback.NameCallback
