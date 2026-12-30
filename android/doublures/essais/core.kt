package androidx.core.view
class WindowInsetsCompat {
    fun getInsets(typeMask: Int): androidx.core.graphics.Insets = TODO("doublure")
    object Type { @JvmStatic fun systemBars() = 1; @JvmStatic fun displayCutout() = 2; @JvmStatic fun ime() = 4 }
}
object ViewCompat { @JvmStatic fun getRootWindowInsets(v: android.view.View): WindowInsetsCompat? = null }
