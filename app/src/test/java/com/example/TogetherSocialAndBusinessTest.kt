package com.example

import com.example.core.SpreadsheetData
import com.example.data.CatalogJsonCodec
import com.example.data.CollaborativeWorkRepository
import com.example.data.GoogleSheetsService
import com.example.data.ProductChatPayload
import com.example.data.SocialMediaCodec
import com.example.data.SocialMediaItem
import com.example.data.SocialRepository
import com.example.data.local.BusinessProductEntity
import com.example.data.local.SocialPostEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TogetherSocialAndBusinessTest {

    @Test
    fun socialFeedFilter_enforcesAudienceAndBlockedUsers() {
        val posts = listOf(
            SocialPostEntity(postId = "p1", authorUid = "friend1", authorName = "Friend", postType = "TEXT", caption = "Public", audience = "PUBLIC"),
            SocialPostEntity(postId = "p2", authorUid = "friend1", authorName = "Friend", postType = "SHORT", caption = "Friends only", audience = "FRIENDS"),
            SocialPostEntity(postId = "p3", authorUid = "stranger", authorName = "Stranger", postType = "TEXT", caption = "Friends only", audience = "FRIENDS"),
            SocialPostEntity(postId = "p4", authorUid = "friend1", authorName = "Friend", postType = "TEXT", caption = "Private", audience = "PRIVATE"),
            SocialPostEntity(postId = "p5", authorUid = "me", authorName = "Me", postType = "TEXT", caption = "My private", audience = "PRIVATE"),
            SocialPostEntity(postId = "p6", authorUid = "blocked", authorName = "Blocked", postType = "TEXT", caption = "Spam", audience = "PUBLIC")
        )

        val visible = SocialRepository.filterFeedPosts(
            posts = posts,
            currentUid = "me",
            friendUids = setOf("friend1"),
            blockedUids = setOf("blocked")
        ).map { it.postId }

        assertEquals(listOf("p1", "p2", "p5"), visible)
    }

    @Test
    fun socialMediaCodec_roundTripsMultiImageAndVideo() {
        val items = listOf(
            SocialMediaItem(type = "IMAGE", uri = "/files/a.jpg", thumbnailBase64 = "AAA", mimeType = "image/jpeg", sizeBytes = 1200),
            SocialMediaItem(type = "SHORT", uri = "https://example.com/v.mp4", mimeType = "video/mp4", durationMs = 15000)
        )
        val decoded = SocialMediaCodec.decode(SocialMediaCodec.encode(items))
        assertEquals(2, decoded.size)
        assertEquals("IMAGE", decoded[0].type)
        assertEquals("AAA", decoded[0].thumbnailBase64)
        assertEquals("SHORT", decoded[1].type)
        assertEquals("https://example.com/v.mp4", decoded[1].uri)
    }

    @Test
    fun productChatPayload_roundTripsAndFormatsPrices() {
        val product = BusinessProductEntity(
            productId = "prod_42",
            businessOwnerUid = "biz_owner",
            businessName = "Lahore Crafts",
            name = "Leather Tote",
            price = 4500.0,
            currency = "PKR",
            category = "Bags",
            stockStatus = "IN_STOCK",
            imagesJson = CatalogJsonCodec.encodeStringList(listOf("b64:THUMB"))
        )
        val payload = ProductChatPayload.fromProduct(product, "Is black color available?")
        val parsed = ProductChatPayload.fromJson(payload.toJson())

        assertNotNull(parsed)
        assertEquals("prod_42", parsed?.productId)
        assertEquals("biz_owner", parsed?.businessOwnerUid)
        assertEquals("Lahore Crafts", parsed?.businessName)
        assertEquals("THUMB", parsed?.thumbnailBase64)
        assertEquals("Is black color available?", parsed?.note)
        assertEquals("Rs 4500", CatalogJsonCodec.formatPrice(4500.0, "PKR"))
        assertEquals("$19.99", CatalogJsonCodec.formatPrice(19.99, "USD"))
    }

    @Test
    fun spreadsheetLwwAndMatrixConversion_resolvesTwoUserEdits() {
        val local = SpreadsheetData(
            rows = 3,
            cols = 3,
            cells = mapOf("A1" to "Item", "B1" to "OldPrice"),
            cellUpdatedAt = mapOf("A1" to 100L, "B1" to 200L),
            updatedAtMs = 200L
        )
        val remote = SpreadsheetData(
            rows = 3,
            cols = 3,
            cells = mapOf("A1" to "ItemUpdated", "B1" to "StalePrice", "C1" to "Qty"),
            cellUpdatedAt = mapOf("A1" to 300L, "B1" to 150L, "C1" to 250L),
            updatedAtMs = 300L
        )
        val merged = SpreadsheetData.mergeLww(local, remote)
        assertEquals("ItemUpdated", merged.cells["A1"])
        assertEquals("OldPrice", merged.cells["B1"])
        assertEquals("Qty", merged.cells["C1"])

        val matrix = CollaborativeWorkRepository.spreadsheetDataToRows(merged)
        assertEquals(listOf("ItemUpdated", "OldPrice", "Qty"), matrix[0])
    }

    @Test
    fun googleSheetsService_extractsIdAndRefusesUnauthenticatedSync() = runBlocking {
        val svc = GoogleSheetsService()
        val id = svc.extractSpreadsheetId("https://docs.google.com/spreadsheets/d/1abcDEF_12345/edit#gid=0")
        assertEquals("1abcDEF_12345", id)
        assertTrue(svc.buildValuesUrl(id, "Sheet1!A1:C10").contains("/1abcDEF_12345/values/Sheet1%21A1%3AC10"))

        val readRes = svc.readValues(id, "Sheet1!A1:C10", accessToken = "")
        assertFalse(readRes.ok)
        assertTrue(readRes.authRequired)

        val pushRes = svc.updateValues(id, "Sheet1!A1:C10", listOf(listOf("A")), accessToken = "")
        assertFalse(pushRes.ok)
        assertTrue(pushRes.authRequired)
    }
}
