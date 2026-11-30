package com.vasmarfas.networkhelm.session

import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class StageTest {

    @Test
    fun aLoginStoppedWhileItIsBusyReportsNoMoreStages() = runTest {
        val seen = mutableListOf<Stage>()
        launch(Stages { seen += it }) {
            stage(Stage.LoggingIn)
            cancel()
            stage(Stage.Device)
        }.join()
        assertEquals(listOf<Stage>(Stage.LoggingIn), seen)
    }
}
