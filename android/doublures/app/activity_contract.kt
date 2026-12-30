package androidx.activity.result.contract
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
abstract class ActivityResultContract<I, O>
class ActivityResultContracts private constructor() {
    class RequestPermission : ActivityResultContract<String, Boolean>()
    open class PickVisualMedia : ActivityResultContract<PickVisualMediaRequest, Uri?>() {
        sealed interface VisualMediaType
        object ImageOnly : VisualMediaType
        object ImageAndVideo : VisualMediaType
    }
    open class PickMultipleVisualMedia(maxItems: Int = 100) : ActivityResultContract<PickVisualMediaRequest, List<Uri>>()
    open class OpenMultipleDocuments : ActivityResultContract<Array<String>, List<Uri>>()
}
