package com.example.carwithin

internal class MotoPlayAttempt(private val id: String, private val startedAt: Long) {
    enum class Outcome(val label: String) { RUNNING("进行中"), CONNECTED("已选定路由"), FAILED("失败"), CANCELLED("已取消") }

    private val steps = linkedMapOf<String, String>()
    private val startedOn = java.time.Instant.now()
    var outcome = Outcome.RUNNING
        private set

    fun step(time: Long, stage: String, detail: String, result: Outcome): String {
        outcome = result
        val elapsed = (time - startedAt).coerceAtLeast(0)
        val event = "+${elapsed}ms $stage · $detail"
        steps.remove(stage)
        steps[stage] = event
        return "MotoPlay [$id] $event · ${outcome.label}"
    }

    fun summary(): String = buildString {
        appendLine("连接编号 $id · ${outcome.label}")
        appendLine("开始时间 $startedOn")
        for (event in steps.values.toList().takeLast(10)) appendLine(event)
    }
}
