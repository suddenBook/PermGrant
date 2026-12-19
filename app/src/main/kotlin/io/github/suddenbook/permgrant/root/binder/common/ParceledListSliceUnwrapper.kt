package io.github.suddenbook.permgrant.root.binder.common

/**
 * Extracts items from Android's hidden ParceledListSlice wrapper returned by Binder list queries.
 *
 * @param slice ParceledListSlice instance or direct List returned by reflection (shape: nullable scalar Any, units: Binder slice or List).
 * @return Flat list of unwrapped non-null elements (shape: [N] Any, units: framework items).
 */
fun unwrapParceledListSlice(slice: Any?): List<Any> {
    if (slice == null) return emptyList()
    if (slice is List<*>) return slice.filterNotNull()
    val getListMethod = slice.javaClass.getMethod("getList")
    val list = getListMethod.invoke(slice) as? List<*> ?: return emptyList()
    return list.filterNotNull()
}
