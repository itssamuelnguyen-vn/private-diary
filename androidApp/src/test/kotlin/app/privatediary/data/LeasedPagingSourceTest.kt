package app.privatediary.data

import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import androidx.paging.PagingState
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LeasedPagingSourceTest {
    private class Numbers : PagingSource<Int, Int>() {
        var loads = 0

        override fun getRefreshKey(state: PagingState<Int, Int>): Int? = 7

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Int> {
            loads++
            return LoadResult.Page(listOf(1, 2, 3), prevKey = null, nextKey = 3)
        }
    }

    private val refresh = LoadParams.Refresh<Int>(key = null, loadSize = 3, placeholdersEnabled = false)

    @Test
    fun `a load runs inside the lease`() = runBlocking<Unit> {
        val delegate = Numbers()
        var inside = false
        val source = LeasedPagingSource(delegate) { load ->
            inside = true
            load().also { inside = false }
        }
        val page = assertIs<LoadResult.Page<Int, Int>>(source.load(refresh))
        assertEquals(listOf(1, 2, 3), page.data)
        assertEquals(1, delegate.loads)
        assertFalse(inside)
    }

    @Test
    fun `a load after the database closed is invalid and never reaches the closed database`() = runBlocking<Unit> {
        val delegate = Numbers()
        val source = LeasedPagingSource<Int>(delegate) { null }
        assertIs<LoadResult.Invalid<Int, Int>>(source.load(refresh))
        assertEquals(0, delegate.loads)
    }

    @Test
    fun `invalidating the database source invalidates the wrapper`() {
        val delegate = Numbers()
        val source = LeasedPagingSource(delegate) { it() }
        delegate.invalidate()
        assertTrue(source.invalid)
    }

    @Test
    fun `invalidating the wrapper invalidates the database source`() {
        val delegate = Numbers()
        val source = LeasedPagingSource(delegate) { it() }
        source.invalidate()
        assertTrue(delegate.invalid)
    }

    @Test
    fun `the refresh key comes from the database source`() {
        val source = LeasedPagingSource(Numbers()) { it() }
        val state = PagingState<Int, Int>(emptyList(), null, PagingConfig(pageSize = 3), 0)
        assertEquals(7, source.getRefreshKey(state))
    }
}
