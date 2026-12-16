package com.savyor.app.domain.model

import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName

@Keep
data class KeyMomentAnalysis(
    @SerializedName("timestamp_sec")
    val timestampSec: Int,
    @SerializedName("label")
    val label: String
)

@Keep
data class ExtractedResource(
    @SerializedName(value = "name", alternate = ["title"])
    val name: String,
    @SerializedName("url")
    val url: String = "",
    @SerializedName("description")
    val description: String = "",
    @SerializedName("kind")
    val kind: String = "DIRECT" // REPO, DIRECT, OFFICIAL, SEARCH
)

@Keep
data class RecipeIngredient(
    @SerializedName("item")
    val item: String,
    @SerializedName("quantity")
    val quantity: String = ""
)

@Keep
data class RecipeStep(
    @SerializedName("step_number")
    val stepNumber: Int,
    @SerializedName("instruction")
    val instruction: String
)

@Keep
data class UnnamedProductHint(
    @SerializedName("timestamp_sec")
    val timestampSec: Int = 0,
    @SerializedName("slide_number")
    val slideNumber: Int? = null,
    @SerializedName("visual_description")
    val visualDescription: String = "",
    @SerializedName("category")
    val category: String = ""
)

@Keep
data class IdentifiedProduct(
    @SerializedName("name")
    val name: String,
    @SerializedName("confidence")
    val confidence: String = "MAYBE", // FOR_SURE | MAYBE
    @SerializedName("reason")
    val reason: String = "",
    @SerializedName("search_url")
    val searchUrl: String = ""
)

@Keep
data class StructuredContent(
    @SerializedName("note_type")
    val noteType: String = "general", // recipe, tutorial, code, workout, listicle, product_review, concept_breakdown, travel_guide, general

    // Recipes
    @SerializedName("ingredients")
    val ingredients: List<RecipeIngredient>? = null,
    @SerializedName("steps")
    val steps: List<RecipeStep>? = null,

    // Code / Tech / Tutorial
    @SerializedName("prerequisites")
    val prerequisites: List<String>? = null,
    @SerializedName("commands")
    val commands: List<String>? = null,
    @SerializedName("code_snippets")
    val codeSnippets: List<String>? = null, // Fenced markdown code blocks

    // Workouts
    @SerializedName("exercises")
    val exercises: List<String>? = null,

    // Listicles / Recommendations
    @SerializedName("items")
    val items: List<String>? = null,

    // Substantive community tips & alternatives from comments
    @SerializedName("comment_insights")
    val commentInsights: List<String>? = null,

    // Identified products via reverse image / visual search
    @SerializedName("identified_products")
    val identifiedProducts: List<IdentifiedProduct>? = null,

    // General sections
    @SerializedName("sections")
    val sections: Map<String, String>? = null
)

@Keep
data class GeminiReelAnalysis(
    @SerializedName("title")
    val title: String,

    @SerializedName("category")
    val category: String,

    @SerializedName("tags")
    val tags: List<String> = emptyList(),

    @SerializedName("summary")
    val summary: String,

    @SerializedName("use_when")
    val useWhen: String = "",

    @SerializedName("visual_memory")
    val visualMemory: String = "",

    @SerializedName("source_language")
    val sourceLanguage: String = "English",

    @SerializedName("transcript")
    val transcript: String = "", // Timestamped English transcript

    @SerializedName("original_transcript")
    val originalTranscript: String? = null, // Optional native transcript if non-English

    @SerializedName("key_takeaways")
    val keyTakeaways: List<String> = emptyList(),

    @SerializedName("caveats")
    val caveats: List<String> = emptyList(),

    @SerializedName("key_moments")
    val keyMoments: List<KeyMomentAnalysis> = emptyList(),

    @SerializedName(value = "extracted_resources", alternate = ["links"])
    val extractedResources: List<ExtractedResource> = emptyList(),

    @SerializedName("structured_content")
    val structuredContent: StructuredContent? = null,

    @SerializedName("unnamed_products")
    val unnamedProducts: List<UnnamedProductHint>? = null,

    @Transient
    val modelUsed: String = ""
)
