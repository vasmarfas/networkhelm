package com.vasmarfas.networkhelm.session

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

// what a connection does while the user waits for it, shown on the screen of the login and under the menu of the router, as WinBox
// shows the download of its descriptions
sealed interface Stage {
    data object Connecting : Stage
    data object LoggingIn : Stage
    data object Console : Stage
    data object Device : Stage
    data object Menu : Stage
    data class Checking(val done: Int, val total: Int) : Stage
    data class Descriptions(val loaded: Long, val total: Long) : Stage
    data class Building(val done: Int, val total: Int) : Stage
    data class Warming(val done: Int, val total: Int) : Stage
}

// the stages go to whoever put this into the context of the coroutine that connects or reads the menu
class Stages(val report: (Stage) -> Unit) : AbstractCoroutineContextElement(Stages) {
    companion object Key : CoroutineContext.Key<Stages>
}

// a login the user stopped or started again reports nothing more over the one that runs now
suspend fun stage(stage: Stage) {
    val context = currentCoroutineContext()
    if (context.isActive) context[Stages]?.report?.invoke(stage)
}
