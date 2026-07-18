package com.example

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.example.data.DocumentEntity
import com.example.ui.DocumentsTab
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel8, sdk = [36])
class GreetingScreenshotTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun greeting_screenshot() {
    val mockDocs = listOf(
      DocumentEntity(
        id = 1,
        title = "Financial_Report_2026.pdf",
        content = "Sample financial report data showing solid performance.",
        charCount = 54,
        indexStatus = "READY"
      ),
      DocumentEntity(
        id = 2,
        title = "RAG_System_Guide.txt",
        content = "Retrieval-Augmented Generation processes documents locally.",
        charCount = 60,
        indexStatus = "INDEXING"
      )
    )

    composeTestRule.setContent {
      MyApplicationTheme {
        DocumentsTab(
          documents = mockDocs,
          searchQuery = "",
          onSearchQueryChange = {},
          onPasteClick = {},
          onImportClick = {},
          onDeleteDoc = {},
          selectedDocIds = setOf(1),
          onToggleSelect = {},
          onSelectAll = {},
          onDeselectAll = {}
        )
      }
    }

    composeTestRule.onRoot().captureRoboImage(filePath = "src/test/screenshots/greeting.png")
  }
}
