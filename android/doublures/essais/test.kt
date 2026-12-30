// Doublures des bibliothèques d'essai Android absentes ici : juste de quoi vérifier que les essais compilent.
package androidx.test.core.app
import android.app.Activity
import android.content.Intent
import androidx.lifecycle.Lifecycle
class ActivityScenario<A : Activity> private constructor() : java.io.Closeable {
    fun interface ActivityAction<A : Activity> { fun perform(activity: A) }
    fun onActivity(action: ActivityAction<A>): ActivityScenario<A> = this
    fun moveToState(state: Lifecycle.State): ActivityScenario<A> = this
    fun recreate(): ActivityScenario<A> = this
    val state: Lifecycle.State get() = Lifecycle.State.RESUMED
    override fun close() {}
    companion object {
        @JvmStatic fun <A : Activity> launch(c: Class<A>): ActivityScenario<A> = ActivityScenario()
        @JvmStatic fun <A : Activity> launch(i: Intent): ActivityScenario<A> = ActivityScenario()
    }
}
