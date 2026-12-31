// Injekt API types expected by compiled Tachiyomi / Mihon extensions (package uy.kohesive.injekt.api).
package uy.kohesive.injekt.api

import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.util.concurrent.ConcurrentHashMap

interface TypeReference<T> {
    val type: Type
}

abstract class FullTypeReference<T> protected constructor() : TypeReference<T> {
    override val type: Type = javaClass.genericSuperclass.let { superClass ->
        if (superClass is ParameterizedType) superClass.actualTypeArguments[0]
        else Any::class.java
    }
}

interface InjektFactory {
    fun <R : Any> getInstance(forType: Type): R
    fun <R : Any> getInstanceOrElse(forType: Type, default: R): R
    fun <R : Any> getInstanceOrElse(forType: Type, default: () -> R): R
    fun <R : Any> getInstanceOrNull(forType: Type): R?
}

interface InjektRegistry {
    fun <T : Any> addSingleton(forType: TypeReference<T>, singleInstance: T)
    fun <T : Any> addSingletonFactory(forType: TypeReference<T>, factoryCalledOnce: () -> T)
    fun <T : Any> addFactory(forType: TypeReference<T>, factoryCalledEveryTime: () -> T)
}

interface InjektRegistrar : InjektRegistry, InjektFactory

/** In-memory registrar: singletons, lazy singletons and per-call factories, looked up by type. */
open class DefaultRegistrar : InjektRegistrar {
    private val resolved = ConcurrentHashMap<Type, Any>()
    private val singletons = ConcurrentHashMap<Type, () -> Any>()
    private val factories = ConcurrentHashMap<Type, () -> Any>()

    override fun <T : Any> addSingleton(forType: TypeReference<T>, singleInstance: T) {
        resolved[forType.type] = singleInstance
    }

    override fun <T : Any> addSingletonFactory(forType: TypeReference<T>, factoryCalledOnce: () -> T) {
        singletons[forType.type] = factoryCalledOnce
    }

    override fun <T : Any> addFactory(forType: TypeReference<T>, factoryCalledEveryTime: () -> T) {
        factories[forType.type] = factoryCalledEveryTime
    }

    @Suppress("UNCHECKED_CAST")
    override fun <R : Any> getInstanceOrNull(forType: Type): R? {
        lookup(forType)?.let { return it as R }
        // A parameterized or subclass type: match the raw class, then any registered instance of it.
        val raw = (forType as? ParameterizedType)?.rawType ?: forType
        if (raw != forType) lookup(raw)?.let { return it as R }
        if (raw is Class<*>) resolved.values.firstOrNull { raw.isInstance(it) }?.let { return it as R }
        return null
    }

    private fun lookup(type: Type): Any? {
        resolved[type]?.let { return it }
        singletons[type]?.let { factory ->
            synchronized(this) {
                resolved[type]?.let { return it }
                return factory().also { resolved[type] = it }
            }
        }
        return factories[type]?.invoke()
    }

    override fun <R : Any> getInstance(forType: Type): R =
        getInstanceOrNull(forType) ?: throw IllegalStateException("Injekt: no binding registered for $forType")

    override fun <R : Any> getInstanceOrElse(forType: Type, default: R): R = getInstanceOrNull(forType) ?: default

    override fun <R : Any> getInstanceOrElse(forType: Type, default: () -> R): R = getInstanceOrNull(forType) ?: default()
}

/** What `Injekt` is: a scope delegating to its registrar (the real library's shape). */
open class InjektScope(val registrar: InjektRegistrar) : InjektRegistrar by registrar

inline fun <reified T : Any> fullType(): TypeReference<T> = object : FullTypeReference<T>() {}

inline fun <reified T : Any> typeRef(): FullTypeReference<T> = object : FullTypeReference<T>() {}

inline fun <reified R : Any> InjektFactory.get(): R = getInstance(fullType<R>().type)

inline fun <reified R : Any> InjektFactory.getOrElse(default: R): R = getInstanceOrElse(fullType<R>().type, default)

inline fun <reified R : Any> InjektFactory.getOrNull(): R? = getInstanceOrNull(fullType<R>().type)

inline fun <reified T : Any> InjektRegistry.addSingleton(singleInstance: T) =
    addSingleton(fullType<T>(), singleInstance)

inline fun <reified T : Any> InjektRegistry.addSingletonFactory(noinline factoryCalledOnce: () -> T) =
    addSingletonFactory(fullType<T>(), factoryCalledOnce)

inline fun <reified T : Any> InjektRegistry.addFactory(noinline factoryCalledEveryTime: () -> T) =
    addFactory(fullType<T>(), factoryCalledEveryTime)
