package de.cleantube.app

import de.cleantube.app.model.VideoCardItem

fun card(
    id: String,
    title: String = "Video $id",
    channel: String = "kanal",
    age: Long = 0,
    order: Int = 0,
    percent: Int = 0
) = VideoCardItem(
    videoId = id,
    title = title,
    thumbnailUrl = "",
    channelKey = channel,
    channelName = channel,
    ageMinutes = age,
    orderInChannel = order,
    percentWatched = percent
)
