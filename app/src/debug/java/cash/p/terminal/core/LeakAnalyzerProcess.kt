package cash.p.terminal.core

import android.app.Application
import leakcanary.LeakCanaryProcess

fun Application.isLeakAnalyzerProcess(): Boolean = LeakCanaryProcess.isInAnalyzerProcess(this)
