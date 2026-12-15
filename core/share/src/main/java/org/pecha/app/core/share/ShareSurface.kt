package org.pecha.app.core.share

/** What is shared; [key] is the backend's `content_type` (`ShareContentType`). Flutter `ShareSurface`. */
enum class ShareSurface(val key: String) {
    Verse("verse"),
    Streak("streak"),
    Plan("plan"),
    PlanDay("plan_day"),
    Poem("poem"),
    Segment("segment"),
    Text("text"),
    Group("group"),
    Event("event"),
    Series("series"),
    Timer("timer"),
    App("app"),
    Post("post"),
    Accumulator("accumulator"),
    RecitationCollection("recitation_collection"),
    Mala("mala"),
}
