package com.vasmarfas.networkhelm.miknative

// a page runs its code on one thread
internal actual fun reentrantLock(): Lock = object : Lock {
    override fun lock() = Unit

    override fun unlock() = Unit
}
