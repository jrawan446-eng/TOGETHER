package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.BusinessCatalogDao
import com.example.data.local.BusinessProductEntity
import com.example.data.local.BusinessProfileEntity
import com.example.data.local.WorkDao
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ProductChatPayload(
    val productId: String,
    val businessOwnerUid: String,
    val businessName: String,
    val name: String,
    val price: Double,
    val currency: String,
    val category: String,
    val stockStatus: String,
    val thumbnailBase64: String = "",
    val note: String = ""
) {
    fun toJson(): String = JSONObject().apply {
        put("productId", productId)
        put("businessOwnerUid", businessOwnerUid)
        put("businessName", businessName)
        put("name", name)
        put("price", price)
        put("currency", currency)
        put("category", category)
        put("stockStatus", stockStatus)
        put("thumbnailBase64", thumbnailBase64)
        put("note", note)
    }.toString()

    companion object {
        fun fromJson(json: String): ProductChatPayload? = runCatching {
            val obj = JSONObject(json)
            val id = obj.optString("productId")
            if (id.isBlank()) return null
            ProductChatPayload(
                productId = id,
                businessOwnerUid = obj.optString("businessOwnerUid"),
                businessName = obj.optString("businessName"),
                name = obj.optString("name"),
                price = obj.optDouble("price", 0.0),
                currency = obj.optString("currency", "USD"),
                category = obj.optString("category", "General"),
                stockStatus = obj.optString("stockStatus", "IN_STOCK"),
                thumbnailBase64 = obj.optString("thumbnailBase64", ""),
                note = obj.optString("note", "")
            )
        }.getOrNull()

        fun fromProduct(product: BusinessProductEntity, note: String = ""): ProductChatPayload {
            val firstImage = CatalogJsonCodec.decodeStringList(product.imagesJson).firstOrNull().orEmpty()
            val thumb = if (firstImage.startsWith("b64:")) firstImage.removePrefix("b64:") else ""
            return ProductChatPayload(
                productId = product.productId,
                businessOwnerUid = product.businessOwnerUid,
                businessName = product.businessName.ifBlank { "Business" },
                name = product.name,
                price = product.price,
                currency = product.currency,
                category = product.category,
                stockStatus = product.stockStatus,
                thumbnailBase64 = thumb,
                note = note
            )
        }
    }
}

object CatalogJsonCodec {
    fun encodeStringList(items: List<String>): String {
        val arr = JSONArray()
        items.map { it.trim() }.filter { it.isNotEmpty() }.forEach { arr.put(it) }
        return arr.toString()
    }

    fun decodeStringList(json: String): List<String> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) add(v)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun formatPrice(price: Double, currency: String): String {
        val symbol = when (currency.uppercase()) {
            "USD" -> "$"
            "PKR" -> "Rs "
            "GBP" -> "£"
            "EUR" -> "€"
            "SAR" -> "SAR "
            "AED" -> "AED "
            else -> "$currency "
        }
        return if (price % 1.0 == 0.0) {
            "$symbol${price.toLong()}"
        } else {
            "$symbol%.2f".format(price)
        }
    }
}

class BusinessAndCatalogRepository(
    private val context: Context,
    private val workDao: WorkDao,
    private val catalogDao: BusinessCatalogDao
) {
    private val tag = "BusinessCatalogRepo"
    private var profilesListener: ListenerRegistration? = null
    private var catalogListener: ListenerRegistration? = null

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun dbOrNull(): FirebaseFirestore? = runCatching {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }.getOrNull()

    private fun currentAuthUid(): String? = runCatching {
        FirebaseAuth.getInstance().currentUser?.uid
    }.getOrNull()

    fun startSync() {
        val db = dbOrNull() ?: return
        stopSync()
        profilesListener = db.collection("business_profiles")
            .whereEqualTo("publicVisible", true)
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                val profiles = snap.documents.mapNotNull { mapDocToBusinessProfile(it) }
                ioScope.launch {
                    runCatching {
                        profiles.forEach { workDao.upsertBusinessProfile(it) }
                    }
                }
            }

        catalogListener = db.collection("business_catalog")
            .whereEqualTo("published", true)
            .orderBy("updatedAtMs", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                val products = snap.documents.mapNotNull { mapDocToProduct(it) }
                ioScope.launch {
                    runCatching {
                        if (products.isNotEmpty()) catalogDao.upsertProducts(products)
                    }
                }
            }
    }

    fun stopSync() {
        profilesListener?.remove()
        profilesListener = null
        catalogListener?.remove()
        catalogListener = null
    }

    suspend fun saveBusinessProfile(profile: BusinessProfileEntity): Result<BusinessProfileEntity> = withContext(Dispatchers.IO) {
        if (profile.companyName.trim().isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Business name is required."))
        }
        val cleaned = profile.copy(
            companyName = profile.companyName.trim().take(80),
            description = profile.description.trim().take(600),
            website = profile.website.trim().take(200),
            contactEmail = profile.contactEmail.trim().take(120),
            contactPhone = profile.contactPhone.trim().take(40),
            addressOrArea = profile.addressOrArea.trim().take(200),
            businessHours = profile.businessHours.trim().take(120),
            updatedAtMs = System.currentTimeMillis()
        )
        workDao.upsertBusinessProfile(cleaned)

        val db = dbOrNull()
        if (db != null && currentAuthUid() == cleaned.ownerUid) {
            runCatching {
                val members = cleaned.teamMemberUidsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                val payload = hashMapOf<String, Any>(
                    "ownerUid" to cleaned.ownerUid,
                    "companyName" to cleaned.companyName,
                    "logoUri" to cleaned.logoUri.take(120_000),
                    "coverUri" to cleaned.coverUri.take(120_000),
                    "industry" to cleaned.industry.take(60),
                    "category" to cleaned.category.take(60),
                    "addressOrArea" to cleaned.addressOrArea,
                    "website" to cleaned.website,
                    "contactEmail" to cleaned.contactEmail,
                    "contactPhone" to cleaned.contactPhone,
                    "businessHours" to cleaned.businessHours,
                    "togetherNumber" to cleaned.togetherNumber,
                    "togetherCountryIso" to cleaned.togetherCountryIso,
                    "description" to cleaned.description,
                    "teamMemberUids" to members.take(25),
                    "publicVisible" to cleaned.publicVisible,
                    "updatedAtMs" to cleaned.updatedAtMs,
                    "updatedAt" to Timestamp.now()
                )
                db.collection("business_profiles").document(cleaned.ownerUid).set(payload).await()
            }.onFailure { err ->
                Log.w(tag, "Cloud business profile sync failed", err)
            }
        }
        Result.success(cleaned)
    }

    suspend fun upsertProduct(product: BusinessProductEntity): Result<BusinessProductEntity> = withContext(Dispatchers.IO) {
        if (product.name.trim().isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Product name is required."))
        }
        if (product.price < 0.0) {
            return@withContext Result.failure(IllegalArgumentException("Price cannot be negative."))
        }
        val finalId = product.productId.ifBlank { "prod_${UUID.randomUUID().toString().replace("-", "").take(14)}" }
        val now = System.currentTimeMillis()
        val cleaned = product.copy(
            productId = finalId,
            name = product.name.trim().take(100),
            description = product.description.trim().take(1000),
            sku = product.sku.trim().take(48),
            category = product.category.trim().ifBlank { "General" }.take(60),
            currency = product.currency.uppercase().ifBlank { "USD" }.take(8),
            stockQty = product.stockQty.coerceAtLeast(0),
            updatedAtMs = now
        )
        catalogDao.upsertProduct(cleaned)

        val db = dbOrNull()
        if (db != null && currentAuthUid() == cleaned.businessOwnerUid) {
            runCatching {
                val payload = hashMapOf<String, Any>(
                    "productId" to cleaned.productId,
                    "businessOwnerUid" to cleaned.businessOwnerUid,
                    "businessName" to cleaned.businessName,
                    "name" to cleaned.name,
                    "description" to cleaned.description,
                    "price" to cleaned.price,
                    "currency" to cleaned.currency,
                    "category" to cleaned.category,
                    "sku" to cleaned.sku,
                    "stockStatus" to cleaned.stockStatus,
                    "stockQty" to cleaned.stockQty,
                    "variantsJson" to cleaned.variantsJson.take(4000),
                    "imagesJson" to cleaned.imagesJson.take(180_000),
                    "published" to cleaned.published,
                    "sortOrder" to cleaned.sortOrder,
                    "inquiryCount" to cleaned.inquiryCount,
                    "viewCount" to cleaned.viewCount,
                    "createdAtMs" to cleaned.createdAtMs,
                    "updatedAtMs" to now,
                    "updatedAt" to Timestamp.now()
                )
                db.collection("business_catalog").document(cleaned.productId).set(payload).await()
            }.onFailure { err ->
                Log.w(tag, "Cloud product sync failed", err)
            }
        }
        Result.success(cleaned)
    }

    suspend fun deleteProduct(product: BusinessProductEntity, requesterUid: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (product.businessOwnerUid != requesterUid) {
            return@withContext Result.failure(SecurityException("Only the business owner can delete this product."))
        }
        catalogDao.deleteProduct(product.productId)
        val db = dbOrNull()
        if (db != null && currentAuthUid() == requesterUid) {
            runCatching {
                db.collection("business_catalog").document(product.productId).delete().await()
            }
        }
        Result.success(Unit)
    }

    suspend fun togglePublished(product: BusinessProductEntity, published: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        catalogDao.setPublished(product.productId, published, now)
        val db = dbOrNull()
        if (db != null && currentAuthUid() == product.businessOwnerUid) {
            runCatching {
                db.collection("business_catalog").document(product.productId)
                    .update(mapOf("published" to published, "updatedAtMs" to now, "updatedAt" to Timestamp.now()))
                    .await()
            }
        }
        Result.success(Unit)
    }

    suspend fun reorderProducts(ownerUid: String, ordered: List<BusinessProductEntity>) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        ordered.forEachIndexed { idx, prod ->
            catalogDao.updateSortOrder(prod.productId, idx, now)
        }
        val db = dbOrNull()
        if (db != null && currentAuthUid() == ownerUid) {
            ordered.forEachIndexed { idx, prod ->
                runCatching {
                    db.collection("business_catalog").document(prod.productId)
                        .update(mapOf("sortOrder" to idx, "updatedAtMs" to now))
                        .await()
                }
            }
        }
    }

    suspend fun recordInquiry(productId: String) = withContext(Dispatchers.IO) {
        catalogDao.incrementInquiryCount(productId)
        val db = dbOrNull() ?: return@withContext
        runCatching {
            db.collection("business_catalog").document(productId)
                .update("inquiryCount", FieldValue.increment(1))
                .await()
        }
    }

    private fun mapDocToBusinessProfile(doc: DocumentSnapshot): BusinessProfileEntity? {
        val ownerUid = doc.getString("ownerUid") ?: doc.id
        val name = doc.getString("companyName") ?: return null
        val teamMembers = (doc.get("teamMemberUids") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.joinToString(",")
            .orEmpty()
        return BusinessProfileEntity(
            ownerUid = ownerUid,
            companyName = name,
            logoUri = doc.getString("logoUri").orEmpty(),
            coverUri = doc.getString("coverUri").orEmpty(),
            industry = doc.getString("industry").orEmpty(),
            category = doc.getString("category").orEmpty().ifBlank { "Retail" },
            addressOrArea = doc.getString("addressOrArea").orEmpty(),
            website = doc.getString("website").orEmpty(),
            contactEmail = doc.getString("contactEmail").orEmpty(),
            contactPhone = doc.getString("contactPhone").orEmpty(),
            businessHours = doc.getString("businessHours").orEmpty(),
            togetherNumber = doc.getString("togetherNumber").orEmpty(),
            togetherCountryIso = doc.getString("togetherCountryIso").orEmpty().ifBlank { "PK" },
            description = doc.getString("description").orEmpty(),
            teamMemberUidsCsv = teamMembers,
            publicVisible = doc.getBoolean("publicVisible") ?: true,
            verifiedBadge = doc.getBoolean("verifiedBadge") ?: false,
            updatedAtMs = doc.getLong("updatedAtMs") ?: System.currentTimeMillis()
        )
    }

    private fun mapDocToProduct(doc: DocumentSnapshot): BusinessProductEntity? {
        val name = doc.getString("name") ?: return null
        val ownerUid = doc.getString("businessOwnerUid") ?: return null
        return BusinessProductEntity(
            productId = doc.getString("productId") ?: doc.id,
            businessOwnerUid = ownerUid,
            businessName = doc.getString("businessName").orEmpty(),
            name = name,
            description = doc.getString("description").orEmpty(),
            price = doc.getDouble("price") ?: 0.0,
            currency = doc.getString("currency").orEmpty().ifBlank { "USD" },
            category = doc.getString("category").orEmpty().ifBlank { "General" },
            sku = doc.getString("sku").orEmpty(),
            stockStatus = doc.getString("stockStatus").orEmpty().ifBlank { "IN_STOCK" },
            stockQty = (doc.getLong("stockQty") ?: 0L).toInt(),
            variantsJson = doc.getString("variantsJson") ?: "[]",
            imagesJson = doc.getString("imagesJson") ?: "[]",
            published = doc.getBoolean("published") ?: true,
            sortOrder = (doc.getLong("sortOrder") ?: 0L).toInt(),
            inquiryCount = (doc.getLong("inquiryCount") ?: 0L).toInt(),
            viewCount = (doc.getLong("viewCount") ?: 0L).toInt(),
            createdAtMs = doc.getLong("createdAtMs") ?: System.currentTimeMillis(),
            updatedAtMs = doc.getLong("updatedAtMs") ?: System.currentTimeMillis()
        )
    }
}
