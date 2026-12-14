package com.vasmarfas.networkhelm.app

interface LockingStorage : Storage {
    suspend fun <T> exclusive(name: String, action: suspend () -> T): T
}
