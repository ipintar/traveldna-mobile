package com.traveldna.app.expense
import com.traveldna.app.trip.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*
class ExpensesStateTest {
    @Test fun amountsAreExactAndCurrencyPrecisionIsEnforced() {
        assertEquals("12.30",expenseAmount("12,3",2))
        assertEquals("100",expenseAmount("100.00",0))
        assertEquals("1.005",expenseAmount("1.005",3))
        assertNull(expenseAmount("0",2)); assertNull(expenseAmount("-1",2)); assertNull(expenseAmount("1.001",2))
        assertNull(expenseAmount("1000000000000",2)); assertNull(expenseAmount("1e5",2))
    }
    private val page="""{"items":[{"id":"one","name":"Ticket","amount":"0.10","category":"ACTIVITIES"}],"page":0,"size":20,"hasNext":false,"totalElements":1,"totalPages":1,"currency":"EUR","fractionDigits":2,"total":"0.30","categories":[{"category":"ACTIVITIES","amount":"0.30"}]}"""
    @Test fun readersCannotWriteAndUncertainEditorWriteNeedsReview() = runTest {
        var writes=0
        val api=TripsApi("https://api.example.com",MockEngine { req ->
            if(req.method!=HttpMethod.Get) { writes++; respond("",HttpStatusCode.InternalServerError) }
            else respond(page,headers=headersOf(HttpHeaders.ContentType,"application/json"))
        })
        try {
            val reader=ExpensesState(api,"trip",TripRole.VIEWER); reader.load()
            assertFalse(reader.save(null,"No","1",ExpenseCategory.FOOD)); assertEquals(0,writes)
            assertEquals("0.30",reader.state.value.summary!!.total)
            val editor=ExpensesState(api,"trip",TripRole.EDITOR); editor.load()
            assertFalse(editor.save(null,"Ticket","1",ExpenseCategory.ACTIVITIES))
            assertTrue(editor.state.value.needsReview)
            assertFalse(editor.save(null,"Ticket","1",ExpenseCategory.ACTIVITIES)); assertEquals(1,writes)
            editor.load(); assertFalse(editor.state.value.needsReview)
        } finally { api.close() }
    }
}
