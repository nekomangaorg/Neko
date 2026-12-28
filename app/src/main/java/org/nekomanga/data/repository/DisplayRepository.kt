package org.nekomanga.data.repository

import com.github.michaelbull.result.Result
import org.nekomanga.domain.display.DisplayPageQuery
import org.nekomanga.domain.display.DisplayPageResult
import org.nekomanga.domain.network.ResultError

interface DisplayRepository {
    suspend fun getPage(page: Int, query: DisplayPageQuery): Result<DisplayPageResult, ResultError>
}
