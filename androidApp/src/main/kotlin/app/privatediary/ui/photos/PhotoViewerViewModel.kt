package app.privatediary.ui.photos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.domain.PhotoActions
import app.privatediary.domain.PhotoInfo
import kotlinx.coroutines.launch

/**
 * The full-screen viewer of an entry's photos (SPEC 4.5, phase 3a). Holds only ids: the route carries the entry id
 * and an index, the images are decoded by [PhotoLoader] into the RAM cache.
 */
class PhotoViewerViewModel(private val entryId: String, private val photos: PhotoActions) : ViewModel() {
    var list: List<PhotoInfo>? by mutableStateOf(null)
        private set

    init {
        viewModelScope.launch { list = photos.photos(entryId) }
    }
}
