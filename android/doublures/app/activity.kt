// Doublures des bibliothèques Android absentes ici (dl.google.com est bloqué) : juste de quoi vérifier que les écrans compilent.
package androidx.activity
open class ComponentActivity : android.app.Activity()
class SystemBarStyle private constructor() {
    companion object {
        fun dark(scrim: Int) = SystemBarStyle()
        fun light(scrim: Int, darkScrim: Int) = SystemBarStyle()
        fun auto(lightScrim: Int, darkScrim: Int) = SystemBarStyle()
    }
}
fun ComponentActivity.enableEdgeToEdge(statusBarStyle: SystemBarStyle = SystemBarStyle.dark(0), navigationBarStyle: SystemBarStyle = SystemBarStyle.dark(0)) {}
