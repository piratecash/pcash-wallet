package cash.p.terminal.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavBackStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HSNavigationPopWalletPagesTest {

    private class FlaggedPage(requiresUnlockedWallet: Boolean) :
        HSPage(requiresUnlockedWallet = requiresUnlockedWallet) {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }

    private class FlaggedSheet(requiresUnlockedWallet: Boolean = false) :
        HSBottomSheet(
            desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = true),
            requiresUnlockedWallet = requiresUnlockedWallet,
        ) {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }

    @Test
    fun popWalletPages_popsFromEarliestWalletPageAboveRootAndDescendants() {
        val root = FlaggedPage(requiresUnlockedWallet = false)
        val settings = FlaggedPage(requiresUnlockedWallet = false)
        val firstWallet = FlaggedPage(requiresUnlockedWallet = true)
        val nestedPublic = FlaggedPage(requiresUnlockedWallet = false)
        val secondWallet = FlaggedPage(requiresUnlockedWallet = true)
        val navigation = HSNavigation(NavBackStack<HSPage>(root, settings, firstWallet, nestedPublic, secondWallet))

        navigation.popWalletPages()

        assertEquals(listOf(root, settings), navigation.backStack.toList())
    }

    @Test
    fun popWalletPages_withoutWalletPage_removesTrailingBottomSheetsOnly() {
        val root = FlaggedPage(requiresUnlockedWallet = false)
        val contacts = FlaggedPage(requiresUnlockedWallet = false)
        val sheet = FlaggedSheet(requiresUnlockedWallet = false)
        val navigation = HSNavigation(NavBackStack<HSPage>(root, contacts, sheet))

        navigation.popWalletPages()

        assertEquals(listOf(root, contacts), navigation.backStack.toList())
    }

    @Test
    fun popWalletPages_withOnlyNonWalletPages_preservesStack() {
        val root = FlaggedPage(requiresUnlockedWallet = false)
        val contacts = FlaggedPage(requiresUnlockedWallet = false)
        val manageAccount = FlaggedPage(requiresUnlockedWallet = false)
        val navigation = HSNavigation(NavBackStack<HSPage>(root, contacts, manageAccount))

        navigation.popWalletPages()

        assertEquals(listOf(root, contacts, manageAccount), navigation.backStack.toList())
    }

    @Test
    fun popWalletPages_cleansUpLaunchersOfPoppedPagesOnly() {
        val root = FlaggedPage(requiresUnlockedWallet = false)
        val kept = FlaggedPage(requiresUnlockedWallet = false)
        val popped = FlaggedPage(requiresUnlockedWallet = true)
        val navigation = HSNavigation(NavBackStack<HSPage>(root, kept, popped))
        navigation.launcherOwners["kept-key"] = kept
        navigation.launches["kept-key"] = Launch(popped, Unit)
        navigation.pendingAnswers["kept-key"] = Answer(popped, "kept")
        navigation.launcherOwners["popped-key"] = popped
        navigation.launches["popped-key"] = Launch(popped, Unit)
        navigation.pendingAnswers["popped-key"] = Answer(popped, "popped")

        navigation.popWalletPages()

        assertTrue("kept-key" in navigation.launcherOwners)
        assertTrue("kept-key" in navigation.launches)
        assertTrue("kept-key" in navigation.pendingAnswers)
        assertFalse("popped-key" in navigation.launcherOwners)
        assertFalse("popped-key" in navigation.launches)
        assertFalse("popped-key" in navigation.pendingAnswers)
    }

    @Test
    fun popWalletPages_rootRequiresUnlockedWallet_neverPopsRootButRemovesTrailingSheets() {
        val root = FlaggedPage(requiresUnlockedWallet = true)
        val sheet = FlaggedSheet(requiresUnlockedWallet = true)
        val navigation = HSNavigation(NavBackStack<HSPage>(root, sheet))

        navigation.popWalletPages()

        assertEquals(listOf(root), navigation.backStack.toList())
    }
}
