package com.horse.jk_bms.connection

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionRuntime(
    val scope: CoroutineScope,
    val monotonicMillis: () -> Long,
    val wallTimeMillis: () -> Long,
) {
    @Inject constructor() : this(
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        { System.nanoTime() / 1_000_000 },
        { System.currentTimeMillis() },
    )
}
