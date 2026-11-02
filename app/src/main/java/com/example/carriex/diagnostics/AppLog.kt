package com.example.carriex.diagnostics

/** All call sites pass operation names and approved scalar fields, never text or envelopes. */
object AppLog {
    @Volatile internal var logger: DiagnosticLogger? = null
    @Volatile private var salt = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
    internal fun configure(value: DiagnosticLogger?, referenceSalt: ByteArray = salt) { salt = referenceSalt.clone(); logger = value }
    fun ref(value: String) = DiagnosticPrivacy.reference(value, salt)
    fun event(component: String, action: String, vararg fields: Pair<String,Any?>, level: String = "INFO") {
        logger?.event(component, action, fields.toList(), level)
    }
    fun failure(component: String, action: String, error: Throwable, vararg fields: Pair<String,Any?>) {
        logger?.failure(component,action,error,fields.toList())
    }
    fun problem(component: String, detail: String) = event(component,"PROBLEM","kind" to DiagnosticPrivacy.errorKind(detail),level="ERROR")
}
