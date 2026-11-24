package dev.oxikt.runtime

import kotlinx.coroutines.Runnable

// The cleaner interface for Object finalization code to run.
// This is the entry point to any implementation that we're using.
//
// The cleaner registers objects and returns cleanables, so now we are
// defining a `UniffiCleaner` with a `UniffiCleaner.Cleanable` to abstract the
// different implementations available at compile time.
interface UniffiCleaner {
    interface Cleanable {
        fun clean()
    }

    fun register(value: Any, cleanUpTask: Runnable): Cleanable

    companion object
}

private external class FinalizationRegistry(cleanup: (heldValue: dynamic) -> Unit) {
    fun register(target: Any, heldValue: Any, unregisterToken: Any)
    fun unregister(unregisterToken: Any): Boolean
}

// The engine runs a task once its object has been collected, unless `clean` ran it first. The
// task must not reference the object, or the object is never collected.
private class FinalizationRegistryCleaner : UniffiCleaner {
    private val registry = FinalizationRegistry { task -> task.unsafeCast<Runnable>().run() }

    override fun register(value: Any, cleanUpTask: Runnable): UniffiCleaner.Cleanable {
        val cleanable = FinalizationRegistryCleanable(registry, cleanUpTask)
        registry.register(value, cleanUpTask, cleanable)
        return cleanable
    }

    private class FinalizationRegistryCleanable(
        private val registry: FinalizationRegistry,
        private val cleanUpTask: Runnable,
    ) : UniffiCleaner.Cleanable {
        override fun clean() {
            // Only the first call to `clean`, before collection, still finds the registration.
            if (registry.unregister(this)) {
                cleanUpTask.run()
            }
        }
    }
}

fun UniffiCleaner.Companion.create(): UniffiCleaner =
    FinalizationRegistryCleaner()
