package com.traveldna.app.expense
import kotlinx.serialization.Serializable
@Serializable
enum class ExpenseCategory { TRANSPORT, ACCOMMODATION, FOOD, ACTIVITIES, SHOPPING, OTHER }
internal val ExpenseCategory.label get() = name.lowercase().replaceFirstChar { it.uppercase() }
@Serializable
data class Expense(val id: String, val name: String, val amount: String, val category: ExpenseCategory)
@Serializable
data class ExpenseCategoryTotal(val category: ExpenseCategory, val amount: String)
@Serializable
data class ExpensePage(val items: List<Expense>, val page: Int, val size: Int, val hasNext: Boolean,
    val totalElements: Long, val totalPages: Int, val currency: String, val fractionDigits: Int,
    val total: String, val categories: List<ExpenseCategoryTotal>)
@Serializable
internal data class ExpenseRequest(val name: String, val amount: String, val category: ExpenseCategory, val currency: String)
@Serializable
internal data class ExpenseCurrencyRequest(val currency: String)
internal fun validExpenseName(name: String) = name.trim().length in 1..120 && name.none { it.code < 32 || it.code == 127 }
// Parse bounded input as decimal digits only; money never passes through floating point.
internal fun expenseAmount(input: String, digits: Int): String? {
    if (digits !in 0..3) return null
    val value = input.trim().replace(',', '.')
    if (!Regex("[0-9]{1,12}(\\.[0-9]{1,3})?").matches(value)) return null
    val parts = value.split('.')
    val fraction = parts.getOrElse(1) { "" }
    if (fraction.drop(digits).any { it != '0' }) return null
    val integer = parts[0].trimStart('0').ifEmpty { "0" }
    val minor = (integer + fraction.take(digits).padEnd(digits,'0')).toLongOrNull() ?: return null
    if (minor <= 0) return null
    return integer + if (digits == 0) "" else "." + fraction.take(digits).padEnd(digits,'0')
}
