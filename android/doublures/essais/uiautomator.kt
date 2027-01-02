package androidx.test.uiautomator
class BySelector
object By {
    @JvmStatic fun res(id: String) = BySelector()
    @JvmStatic fun res(id: java.util.regex.Pattern) = BySelector()
    @JvmStatic fun text(t: java.util.regex.Pattern) = BySelector()
    @JvmStatic fun res(pkg: String, id: String) = BySelector()
    @JvmStatic fun text(t: String) = BySelector()
    @JvmStatic fun textContains(t: String) = BySelector()
    @JvmStatic fun pkg(p: String) = BySelector()
    @JvmStatic fun desc(d: String) = BySelector()
    @JvmStatic fun clazz(c: String) = BySelector()
}
class UiObject2 { fun click() {}; val text: String? get() = null; val resourceName: String? get() = null }
abstract class Condition<T, U>
abstract class SearchCondition<U> : Condition<UiDevice, U>()
object Until {
    @JvmStatic fun findObject(s: BySelector): SearchCondition<UiObject2?> = TODO("doublure")
    @JvmStatic fun hasObject(s: BySelector): SearchCondition<Boolean> = TODO("doublure")
    @JvmStatic fun gone(s: BySelector): SearchCondition<Boolean> = TODO("doublure")
}
class UiDevice private constructor() {
    fun findObject(s: BySelector): UiObject2? = null
    fun findObjects(s: BySelector): List<UiObject2> = emptyList()
    fun hasObject(s: BySelector): Boolean = false
    fun <U> wait(c: SearchCondition<U>, ms: Long): U = TODO("doublure")
    fun waitForIdle() {}
    fun waitForIdle(ms: Long) {}
    fun executeShellCommand(cmd: String): String = ""
    fun pressBack(): Boolean = true
    fun pressHome(): Boolean = true
    fun setOrientationLeft() {}
    fun setOrientationRight() {}
    fun setOrientationNatural() {}
    fun unfreezeRotation() {}
    val displayWidth: Int get() = 0
    val displayHeight: Int get() = 0
    fun click(x: Int, y: Int): Boolean = true
    companion object { @JvmStatic fun getInstance(i: android.app.Instrumentation) = UiDevice() }
}
