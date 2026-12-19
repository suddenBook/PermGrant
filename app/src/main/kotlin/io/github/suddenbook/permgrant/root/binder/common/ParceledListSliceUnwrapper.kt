package io.github.suddenbook.permgrant.root.binder.common

/** Extracts items from Android's hidden ParceledListSlice wrapper returned by Binder list queries. */
fun unwrapParceledListSlice(slice: Any?): List<Any> {
    if (slice == null) return emptyList()
    if (slice is List<*>) return slice.filterNotNull()
    val getListMethod = slice.javaClass.getMethod("getList")
    val list = getListMethod.invoke(slice) as? List<*> ?: return emptyList()
    return list.filterNotNull()
}
