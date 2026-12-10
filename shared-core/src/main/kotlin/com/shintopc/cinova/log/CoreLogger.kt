package com.shintopc.cinova.log

/**
 * Platform-independent logging abstraction for shared modules.
 */
interface CoreLogger {
    fun d(tag: String, message: String)
    fun i(tag: String, message: String)
    fun w(tag: String, message: String, throwable: Throwable? = null)
    fun e(tag: String, message: String, throwable: Throwable? = null)
}

object NoopCoreLogger : CoreLogger {
    override fun d(tag: String, message: String) = Unit
    override fun i(tag: String, message: String) = Unit
    override fun w(tag: String, message: String, throwable: Throwable?) = Unit
    override fun e(tag: String, message: String, throwable: Throwable?) = Unit
}

object ConsoleCoreLogger : CoreLogger {
    override fun d(tag: String, message: String) {
        println("D/$tag: $message")
    }

    override fun i(tag: String, message: String) {
        println("I/$tag: $message")
    }

    override fun w(tag: String, message: String, throwable: Throwable?) {
        System.err.println("W/$tag: $message")
        throwable?.printStackTrace(System.err)
    }

    override fun e(tag: String, message: String, throwable: Throwable?) {
        System.err.println("E/$tag: $message")
        throwable?.printStackTrace(System.err)
    }
}
