package androidx.compose.ui.platform
import androidx.compose.runtime.staticCompositionLocalOf
val LocalContext = staticCompositionLocalOf<android.content.Context> { error("doublure") }
val LocalView = staticCompositionLocalOf<android.view.View> { error("doublure") }
val LocalConfiguration = staticCompositionLocalOf<android.content.res.Configuration> { error("doublure") }
