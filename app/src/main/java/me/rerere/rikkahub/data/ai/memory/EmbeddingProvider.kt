package me.rerere.rikkahub.data.ai.memory

/** A single, cancellable batch. Vectors must be returned in input order. */
internal fun interface EmbeddingProvider {
    suspend fun embed(texts: List<String>): List<FloatArray>
}
