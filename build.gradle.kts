// 顶层构建文件：插件版本在此统一声明，app 模块只 apply。
// 版本线参考精排阅读器（AGP 8.7.2 / compileSdk 35）与 Yomari CI。
plugins {
    id("com.android.application") version "8.10.1" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.11" apply false
}

// CI 诊断：注册 Kotlin 编译错误 problem matcher，失败时把失败原因链与
// 单测报告以 ::error:: 注解打印（Actions 日志需登录，注解可公开查）。
val ciErrorLog = mutableListOf<String>()
try {
    val lm = (gradle as org.gradle.api.internal.GradleInternal).services
        .get(org.gradle.internal.logging.LoggingManagerInternal::class.java)
    lm.addOutputEventListener { event ->
        if (event is org.gradle.internal.logging.events.LogEvent &&
            event.logLevel == org.gradle.api.logging.LogLevel.ERROR
        ) {
            synchronized(ciErrorLog) { if (ciErrorLog.size < 80) ciErrorLog.add(event.message ?: "") }
        }
    }
} catch (t: Throwable) {
    println("::warning::ci log capture unavailable: ${t.message}")
}
gradle.buildFinished {
    val failure = this.failure ?: return@buildFinished
    var e: Throwable? = failure
    var depth = 0
    while (e != null && depth < 8) {
        val msg = (e.message ?: "").replace("\n", " | ").take(900)
        println("::error::BUILDFAIL ${e.javaClass.simpleName}: $msg")
        e = e.cause
        depth++
    }
    synchronized(ciErrorLog) {
        ciErrorLog.forEach { println("::error::LOGERR " + it.replace("\n", " | ").take(900)) }
    }
    val reports = file("app/build/test-results")
    if (reports.exists()) {
        // 注解每步上限约 10 条：先汇总计数，非 Robolectric 拉取失败
        // （网络抖动、成批重复）优先逐条打，拉取失败只打一条汇总，
        // 防真失败被重复注解挤掉看不见
        val failures = mutableListOf<Pair<String, String>>()
        reports.walkTopDown().filter { it.extension == "xml" }.forEach { f ->
            val text = f.readText()
            Regex("""<(?:failure|error) message="([^"]*)"""").findAll(text).forEach { m ->
                val before = text.substring(0, m.range.first)
                val caseAt = before.lastIndexOf("<testcase name=\"")
                val caseName = if (caseAt >= 0) {
                    before.substring(caseAt + 16).substringBefore("\"")
                } else {
                    "?"
                }
                failures.add(
                    "${f.name}#$caseName" to
                        m.groupValues[1].replace("\n", " | ").take(700),
                )
            }
        }
        val roboFetch = failures.filter { it.second.contains("Failed to fetch maven artifact") }
        val real = failures.filterNot { it.second.contains("Failed to fetch maven artifact") }
        println("::error::TESTSUMMARY total=${failures.size} robolectricFetch=${roboFetch.size} real=${real.size}")
        real.distinct().take(6).forEach { (name, msg) ->
            println("::error::TESTFAIL $name: $msg")
        }
        if (roboFetch.isNotEmpty()) {
            println("::error::TESTFAIL robolectricFetch x${roboFetch.size}: ${roboFetch.first().second}")
        }
    }
}

// CI 的 gradle 8.11.1 只用来生成 wrapper jar；wrapper 本体升到 8.14.3
// （KSP 2.3 / AGP 8.12 需要 Gradle 8.13+），gradlew 实际下载此版本。
tasks.wrapper {
    gradleVersion = "8.14.3"
    distributionType = Wrapper.DistributionType.BIN
}
