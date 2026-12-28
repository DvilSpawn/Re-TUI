package android.content

/** The SDK's stub throws from every method; app lists only need the two names and equality. */
data class ComponentName(val packageName: String, val className: String)
