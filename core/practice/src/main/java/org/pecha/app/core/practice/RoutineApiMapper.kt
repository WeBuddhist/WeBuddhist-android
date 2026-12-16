package org.pecha.app.core.practice

/*
 * API bodies to the routine and back. Ported from Flutter
 * `practice/data/utils/routine_api_mapper.dart` (WeBuddhist-app d3a07e671).
 */

/** No routine yet is an empty one. Blocks by time of day. */
fun routineDataFromApiResponse(response: RoutineResponse?): RoutineData {
    if (response == null) return RoutineData()
    return RoutineData(
        blocks = response.timeBlocks.mapNotNull(::routineBlockFromDto),
        apiRoutineId = response.id,
    ).sortedByTime()
}

/** Null when `time_int` is not a time of day. Sessions by display order. */
fun routineBlockFromDto(dto: TimeBlockDto): RoutineBlock? {
    val time = hhmmToTime(dto.timeInt) ?: return null
    return RoutineBlock(
        id = dto.id,
        time = time,
        title = RoutineBlock.normalizeTitle(dto.title),
        notificationEnabled = dto.notificationEnabled,
        apiTimeBlockId = dto.id,
        items = dto.sessions.sortedBy { it.displayOrder }.map(::routineItemFromSessionDto),
    )
}

fun routineItemFromSessionDto(s: SessionDto): RoutineItem = RoutineItem(
    // A block may hold one timer twice, so a timer item keeps its session
    // row's id; the saved timer's id is on [RoutineItem.timer].
    id = if (s.sessionType == SessionType.TIMER) s.id else s.sourceId,
    title = s.title,
    coverImage = s.coverImage,
    type = s.sessionType.toItemType(),
    enrolledAt = s.startedAt,
    language = s.language.ifEmpty { null },
    startDate = s.startDate,
    currentPlanId = s.currentPlanId?.ifEmpty { null } ?: s.sourceId.takeIf { s.sessionType == SessionType.PLAN },
    currentPlanTitle = s.currentPlanTitle,
    durationMs = s.durationMs,
    firstSegment = s.firstSegment,
    itemCount = s.itemCount,
    rawSessionType = s.rawSessionType,
    timer = s.timer.takeIf { s.sessionType == SessionType.TIMER },
)

/** The body of a time block create or update. */
fun routineBlockToRequest(block: RoutineBlock) = TimeBlockRequest(
    time = formatRoutineTime24h(block.time),
    timeInt = timeToHHMM(block.time),
    title = block.title,
    notificationEnabled = block.notificationEnabled,
    sessions = sessionsForBlock(block),
)

private fun sessionsForBlock(block: RoutineBlock): List<SessionRequest> =
    block.items.mapIndexedNotNull { index, item ->
        // A timer without a duration cannot be synced; the backend would refuse it.
        if (item.type == RoutineItemType.TIMER && item.durationMs == null) return@mapIndexedNotNull null
        SessionRequest(
            sessionType = item.type.toSessionType(),
            // A timer links by its saved timer's id; a bare duration's
            // item id is the session row's, which the API would refuse.
            sourceId = if (item.type == RoutineItemType.TIMER) item.timer?.id.orEmpty() else item.id,
            // Flutter numbers by position in the block, skipped items included.
            displayOrder = index,
            durationMs = item.durationMs,
            rawSessionType = item.rawSessionType,
        )
    }

private fun SessionType.toItemType() = when (this) {
    SessionType.PLAN -> RoutineItemType.PLAN
    SessionType.SERIES -> RoutineItemType.SERIES
    SessionType.RECITATION -> RoutineItemType.RECITATION
    SessionType.TIMER -> RoutineItemType.TIMER
    SessionType.ACCUMULATOR -> RoutineItemType.ACCUMULATOR
    SessionType.GROUP_RECITATION_COLLECTION -> RoutineItemType.GROUP_RECITATION_COLLECTION
    SessionType.RECITATION_COLLECTION -> RoutineItemType.MY_RECITATION_COLLECTION
    SessionType.GROUP_ACCUMULATOR -> RoutineItemType.GROUP_ACCUMULATOR
    SessionType.UNKNOWN -> RoutineItemType.UNKNOWN
}

private fun RoutineItemType.toSessionType() = when (this) {
    RoutineItemType.PLAN -> SessionType.PLAN
    RoutineItemType.SERIES -> SessionType.SERIES
    RoutineItemType.RECITATION -> SessionType.RECITATION
    RoutineItemType.TIMER -> SessionType.TIMER
    RoutineItemType.ACCUMULATOR -> SessionType.ACCUMULATOR
    RoutineItemType.GROUP_RECITATION_COLLECTION -> SessionType.GROUP_RECITATION_COLLECTION
    RoutineItemType.MY_RECITATION_COLLECTION -> SessionType.RECITATION_COLLECTION
    RoutineItemType.GROUP_ACCUMULATOR -> SessionType.GROUP_ACCUMULATOR
    RoutineItemType.UNKNOWN -> SessionType.UNKNOWN
}
