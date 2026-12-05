package app.privatediary.data

import androidx.paging.PagingSource
import androidx.paging.PagingState

/**
 * A [PagingSource] whose loads run through [use], so the database cannot close under a load (SPEC 6.6). [use] returns
 * null once the database it was made for is closed or locked: the load returns [PagingSource.LoadResult.Invalid] and
 * Paging asks for a new source. Invalidation goes both ways with [delegate].
 */
internal class LeasedPagingSource<V : Any>(
    private val delegate: PagingSource<Int, V>,
    private val use: suspend (suspend () -> LoadResult<Int, V>) -> LoadResult<Int, V>?,
) : PagingSource<Int, V>() {
    init {
        delegate.registerInvalidatedCallback { invalidate() }
        registerInvalidatedCallback { delegate.invalidate() }
    }

    override val jumpingSupported: Boolean get() = delegate.jumpingSupported

    override val keyReuseSupported: Boolean get() = delegate.keyReuseSupported

    override fun getRefreshKey(state: PagingState<Int, V>): Int? = delegate.getRefreshKey(state)

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, V> =
        use { delegate.load(params) } ?: LoadResult.Invalid()
}
