package com.traveldna.app.expense

import com.traveldna.app.trip.TripApiException
import com.traveldna.app.trip.TripNotFoundException
import com.traveldna.app.trip.TripRole
import com.traveldna.app.trip.TripsApi
import com.traveldna.app.trip.canEditPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ExpensesUiState(val items: List<Expense> = emptyList(), val summary: ExpensePage? = null, val page: Int = 0,
    val hasNext: Boolean = false, val totalElements: Long = 0, val loaded: Boolean = false,
    val busy: Boolean = false, val needsReview: Boolean = false, val unavailable: Boolean = false, val error: String? = null)

class ExpensesState(private val api: TripsApi, private val tripId: String, private val role: TripRole) {
    private val mutableState = MutableStateFlow(ExpensesUiState())
    val state = mutableState.asStateFlow()
    private val operation = Mutex()

    suspend fun load(page: Int = 0) = operation.withLock { read(page, clearReview = true) }
    suspend fun refreshLive() = operation.withLock { read(state.value.page, clearReview = false) }

    private suspend fun read(page: Int, clearReview: Boolean) {
        mutableState.value = state.value.copy(busy = true, error = null)
        try {
            fetch(page.coerceAtLeast(0))
            if (clearReview) mutableState.value = state.value.copy(needsReview = false)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: TripNotFoundException) {
            mutableState.value = ExpensesUiState(unavailable = true)
        } catch (error: Exception) {
            mutableState.value = state.value.copy(error = error.message ?: "Could not load expenses. Please refresh.")
        } finally { mutableState.value = state.value.copy(busy = false) }
    }

    private suspend fun fetch(page: Int) {
        val result = api.getExpenses(tripId, page)
        require(result.page == page && result.size in 1..100 && result.items.size <= result.size && result.totalElements >= 0)
        require(result.items.distinctBy { it.id }.size == result.items.size && result.items.all {
            it.id.isNotBlank() && validExpenseName(it.name) && expenseAmount(it.amount, result.fractionDigits) != null
        })
        if (page > 0 && result.items.isEmpty()) { fetch(0); return }
        mutableState.value = state.value.copy(items = result.items, summary = result, page = page, hasNext = result.hasNext,
            totalElements = result.totalElements, loaded = true, unavailable = false)
    }

    suspend fun save(id: String?, name: String, amount: String, category: ExpenseCategory): Boolean {
        val summary = state.value.summary ?: return false
        val normalized = expenseAmount(amount, summary.fractionDigits) ?: return false
        if (!validExpenseName(name)) return false
        return write(firstPage = id == null) {
            api.saveExpense(tripId, id, name.trim(), normalized, category, summary.currency)
        }
    }

    suspend fun currency(code: String): Boolean = write { api.setExpenseCurrency(tripId, code.trim().uppercase()) }
    suspend fun delete(item: Expense) = write { api.deleteExpense(tripId, item.id) }

    private suspend fun write(firstPage: Boolean = false, block: suspend () -> Unit): Boolean {
        if (!role.canEditPlan || state.value.needsReview || !state.value.loaded || !operation.tryLock()) return false
        mutableState.value = state.value.copy(busy = true, error = null)
        try {
            block()
            // Reload one page to keep server ordering, totals and concurrent edits authoritative.
            fetch(if (firstPage) 0 else state.value.page)
            return true
        } catch (cancelled: CancellationException) {
            mutableState.value = state.value.copy(needsReview = true, error = "The action was interrupted. Refresh and check before trying again.")
            throw cancelled
        } catch (error: Exception) {
            mutableState.value = state.value.copy(needsReview = true,
                error = (error as? TripApiException)?.message ?: "Could not confirm the change. Refresh and check before trying again.")
        } finally { mutableState.value = state.value.copy(busy = false); operation.unlock() }
        return false
    }
}
