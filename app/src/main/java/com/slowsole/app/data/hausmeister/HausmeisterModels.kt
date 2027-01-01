package com.slowsole.app.data.hausmeister

data class HausmeisterEntry(
    val id: Long,
    val createdAtEpochMs: Long,
    val screen: String,
    val text: String,
    val attachments: List<String> = emptyList()
)
