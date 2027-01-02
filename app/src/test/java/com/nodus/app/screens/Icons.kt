package com.nodus.app
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.nodus.app.ui.Glyphs
import org.junit.Assert.*
import org.junit.Test
class GlyphSame {
    @Test fun same() {
        val all: List<Triple<String, ImageVector, ImageVector>> = listOf(
            Triple("AccountTree", Icons.Rounded.AccountTree, Glyphs.AccountTree),
            Triple("Add", Icons.Rounded.Add, Glyphs.Add),
            Triple("AltRoute", Icons.AutoMirrored.Rounded.AltRoute, Glyphs.AltRoute),
            Triple("ArrowBack", Icons.AutoMirrored.Rounded.ArrowBack, Glyphs.ArrowBack),
            Triple("ArrowDropDown", Icons.Rounded.ArrowDropDown, Glyphs.ArrowDropDown),
            Triple("AttachFile", Icons.Rounded.AttachFile, Glyphs.AttachFile),
            Triple("CallSplit", Icons.AutoMirrored.Rounded.CallSplit, Glyphs.CallSplit),
            Triple("Close", Icons.Rounded.Close, Glyphs.Close),
            Triple("ContentCopy", Icons.Rounded.ContentCopy, Glyphs.ContentCopy),
            Triple("Delete", Icons.Rounded.Delete, Glyphs.Delete),
            Triple("DocumentScanner", Icons.Rounded.DocumentScanner, Glyphs.DocumentScanner),
            Triple("Download", Icons.Rounded.Download, Glyphs.Download),
            Triple("Edit", Icons.Rounded.Edit, Glyphs.Edit),
            Triple("KeyboardArrowLeft", Icons.AutoMirrored.Rounded.KeyboardArrowLeft, Glyphs.KeyboardArrowLeft),
            Triple("KeyboardArrowRight", Icons.AutoMirrored.Rounded.KeyboardArrowRight, Glyphs.KeyboardArrowRight),
            Triple("KeyboardDoubleArrowUp", Icons.Rounded.KeyboardDoubleArrowUp, Glyphs.KeyboardDoubleArrowUp),
            Triple("Lock", Icons.Rounded.Lock, Glyphs.Lock),
            Triple("Menu", Icons.Rounded.Menu, Glyphs.Menu),
            Triple("MoreVert", Icons.Rounded.MoreVert, Glyphs.MoreVert),
            Triple("PushPin", Icons.Rounded.PushPin, Glyphs.PushPin),
            Triple("Redo", Icons.AutoMirrored.Rounded.Redo, Glyphs.Redo),
            Triple("Refresh", Icons.Rounded.Refresh, Glyphs.Refresh),
            Triple("Send", Icons.AutoMirrored.Rounded.Send, Glyphs.Send),
            Triple("Settings", Icons.Rounded.Settings, Glyphs.Settings),
            Triple("Share", Icons.Rounded.Share, Glyphs.Share),
            Triple("Stop", Icons.Rounded.Stop, Glyphs.Stop),
            Triple("TravelExplore", Icons.Rounded.TravelExplore, Glyphs.TravelExplore),
            Triple("Undo", Icons.AutoMirrored.Rounded.Undo, Glyphs.Undo),
        )
        assertEquals(28, all.size)
        all.forEach { (n, a, b) -> assertEquals(n, a.root, b.root); assertEquals(n, a.autoMirror, b.autoMirror); assertEquals(n, a.defaultWidth, b.defaultWidth); assertEquals(n, a.defaultHeight, b.defaultHeight); assertEquals(n, a.viewportWidth, b.viewportWidth); assertEquals(n, a.tintColor, b.tintColor); assertEquals(n, a.tintBlendMode, b.tintBlendMode); assertTrue(n, a.root.iterator().hasNext()) }
    }
}
