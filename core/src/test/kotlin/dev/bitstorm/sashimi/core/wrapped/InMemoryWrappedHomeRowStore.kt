package dev.bitstorm.sashimi.core.wrapped

/** Test double: [WrappedHomeRowStore] without a device. */
class InMemoryWrappedHomeRowStore : WrappedHomeRowStore {
    private val years = mutableMapOf<String, MutableSet<Int>>()

    override fun dismissedYears(account: String?): Set<Int> = account?.let { years[it]?.toSet() }.orEmpty()

    override fun dismiss(
        account: String?,
        year: Int,
    ) {
        if (account != null) years.getOrPut(account) { mutableSetOf() } += year
    }
}
