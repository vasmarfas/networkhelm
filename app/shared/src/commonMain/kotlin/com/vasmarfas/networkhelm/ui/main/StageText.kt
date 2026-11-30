package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.Composable
import com.vasmarfas.networkhelm.session.Stage
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.stage_building
import networkhelm.app.shared.generated.resources.stage_checking
import networkhelm.app.shared.generated.resources.stage_connecting
import networkhelm.app.shared.generated.resources.stage_console
import networkhelm.app.shared.generated.resources.stage_descriptions
import networkhelm.app.shared.generated.resources.stage_device
import networkhelm.app.shared.generated.resources.stage_login
import networkhelm.app.shared.generated.resources.stage_menu
import networkhelm.app.shared.generated.resources.stage_warming

@Composable
internal fun stageText(stage: Stage): String = when (stage) {
    Stage.Connecting -> stringResource(Res.string.stage_connecting)
    Stage.LoggingIn -> stringResource(Res.string.stage_login)
    Stage.Console -> stringResource(Res.string.stage_console)
    Stage.Device -> stringResource(Res.string.stage_device)
    Stage.Menu -> stringResource(Res.string.stage_menu)
    is Stage.Checking -> stringResource(Res.string.stage_checking, stage.done, stage.total)
    is Stage.Descriptions -> stringResource(Res.string.stage_descriptions, (stage.loaded + 1023) / 1024, (stage.total + 1023) / 1024)
    is Stage.Building -> stringResource(Res.string.stage_building, stage.done, stage.total)
    is Stage.Warming -> stringResource(Res.string.stage_warming, stage.done, stage.total)
}

// the share of a stage that counts what it has done, for the bar under its text
internal fun stageShare(stage: Stage): Float? = when (stage) {
    is Stage.Checking -> stage.done.toFloat() / stage.total
    is Stage.Descriptions -> if (stage.total > 0) stage.loaded.toFloat() / stage.total else null
    is Stage.Building -> stage.done.toFloat() / stage.total
    is Stage.Warming -> stage.done.toFloat() / stage.total
    else -> null
}
