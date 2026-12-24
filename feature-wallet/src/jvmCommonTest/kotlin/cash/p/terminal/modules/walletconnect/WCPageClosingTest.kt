package cash.p.terminal.modules.walletconnect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class WCPageClosingTest {

    private class TestPage : HSPage() {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }

    private val root = TestPage()
    private val beneath = TestPage()
    private val page = TestPage()
    private val covering = TestPage()

    @Test
    fun closeOnceOnTop_pageOnTop_closesOnlyIt() = runTest {
        val navigation = HSNavigation(NavBackStack(root, beneath, page))

        backgroundScope.launch { navigation.closeOnceOnTop(page) }
        applySnapshots()

        assertEquals(listOf<HSPage>(root, beneath), navigation.backStack.toList())
    }

    @Test
    fun closeOnceOnTop_pageCovered_closesAfterItIsUncovered() = runTest {
        val navigation = HSNavigation(NavBackStack(root, beneath, page, covering))

        backgroundScope.launch { navigation.closeOnceOnTop(page) }
        applySnapshots()
        assertEquals(listOf<HSPage>(root, beneath, page, covering), navigation.backStack.toList())

        navigation.navigateUp()
        applySnapshots()

        assertEquals(listOf<HSPage>(root, beneath), navigation.backStack.toList())
    }

    @Test
    fun closeOnceOnTop_pageAlreadyPopped_keepsPageBeneath() = runTest {
        val navigation = HSNavigation(NavBackStack(root, beneath, page))
        navigation.navigateUp()

        backgroundScope.launch { navigation.closeOnceOnTop(page) }
        applySnapshots()

        assertEquals(listOf<HSPage>(root, beneath), navigation.backStack.toList())
    }

    private fun TestScope.applySnapshots() {
        runCurrent()
        Snapshot.sendApplyNotifications()
        runCurrent()
    }
}
