package com.traveldna.app.export
import androidx.compose.runtime.*
import platform.UIKit.*
@Composable internal actual fun rememberPlanPrinter(): (String,String)->Unit = remember {
    { title,html ->
        val controller=UIPrintInteractionController.sharedPrintController()
        controller.printInfo=UIPrintInfo.printInfo().apply { jobName=title.take(120) }
        controller.printFormatter=UIMarkupTextPrintFormatter(markupText=html)
        controller.presentAnimated(true,null)
        Unit
    }
}
