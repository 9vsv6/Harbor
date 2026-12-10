// Injekt-compatible DI for Tachiyomi / Mihon extension APKs.
// Binary layout follows the real library (mihonapp/injekt, package uy.kohesive.injekt): extensions
// compiled against it call the static getter `uy.kohesive.injekt.InjektKt.getInjekt()` and then
// `InjektScope.getInstance(Type)` / `InjektFactory.getInstance(Type)`, so `Injekt` must be a
// top-level property in a file named Injekt.kt, not an object.
@file:JvmName("InjektKt")

package uy.kohesive.injekt

import uy.kohesive.injekt.api.DefaultRegistrar
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.fullType

@Volatile
var Injekt: InjektScope = InjektScope(DefaultRegistrar())

inline fun <reified T : Any> injectLazy(): Lazy<T> = lazy { Injekt.getInstance<T>(fullType<T>().type) }

inline fun <reified T : Any> injectValue(): Lazy<T> = lazyOf(Injekt.getInstance<T>(fullType<T>().type))
