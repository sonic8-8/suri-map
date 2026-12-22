package com.surimap.core.sync

import java.util.concurrent.atomic.AtomicLong

// 같은 밀리초에 저장한 요청도 저장한 순서대로 전송되도록 겹치지 않는 순번을 준다.
object OutboxSequence {
    private val last = AtomicLong()

    fun next(): Long = last.updateAndGet { previous -> maxOf(previous + 1, System.currentTimeMillis()) }
}
