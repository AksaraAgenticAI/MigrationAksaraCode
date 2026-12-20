package my.aksara.nativeapp.feature.studio.video

/** Authored motion-oriented prompts. Output stays portrait 9:16 regardless of template. */
internal data class VideoTemplate(val id: String, val title: String, val artwork: String, val mode: VideoMode, val prompt: String)

internal object VideoTemplates {
    val all = listOf(
        VideoTemplate("rain-street", "City After Rain", "video", VideoMode.TEXT_TO_VIDEO,
            "Slow vertical dolly along a Malaysian street after monsoon rain, neon reflections rippling in puddles, light drizzle, cinematic night atmosphere"),
        VideoTemplate("morning-valley", "Morning Valley", "video", VideoMode.TEXT_TO_VIDEO,
            "Gentle aerial rise over a misty mountain valley at sunrise, river winding below, soft golden light, natural colors, calm motion"),
        VideoTemplate("manuscript", "Living Manuscript", "video", VideoMode.TEXT_TO_VIDEO,
            "Close-up of handwritten pages turning by candlelight, ink subtly shimmering, warm chiaroscuro, slow poetic movement, no legible text"),
        VideoTemplate("product", "Product Reveal", "video", VideoMode.TEXT_TO_VIDEO,
            "Slow orbit around a sculptural matte object on dark basalt, rim light sweeping across the surface, premium product commercial, smooth motion"),
        VideoTemplate("animate-photo", "Animate Photo", "image", VideoMode.IMAGE_TO_VIDEO,
            "Bring the reference image to life with subtle natural motion: drifting air, soft light changes and a slow camera push-in, keep the subject faithful"),
        VideoTemplate("portrait-motion", "Portrait Motion", "image", VideoMode.IMAGE_TO_VIDEO,
            "Animate the portrait with a gentle breath, natural blink and slight head turn, background softly moving, realistic and faithful to the reference"),
    )
}

internal data class VideoPromptIdea(val category: String, val title: String, val prompt: String)

internal object VideoPromptIdeas {
    val categories = listOf("All", "Cinematic", "Nature", "Literature", "Motion")
    val all = listOf(
        VideoPromptIdea("Cinematic", "Silent Orbit", "An astronaut drifting above a blue planet as sunrise spreads across the atmosphere, slow vertical camera tilt"),
        VideoPromptIdea("Cinematic", "Night Market", "Handheld walk through a glowing Malaysian night market, steam rising from food stalls, shallow depth of field"),
        VideoPromptIdea("Nature", "Fern Dew", "Macro of dew sliding down a tropical fern leaf in morning light, gentle breeze"),
        VideoPromptIdea("Nature", "Ocean Glass", "Underwater view of sunlight beams moving through clear turquoise water, small fish passing"),
        VideoPromptIdea("Literature", "Library of Stars", "A celestial library where constellations slowly rearrange between floating shelves, amber and sapphire light"),
        VideoPromptIdea("Literature", "Between Moments", "An antique clock half submerged in a still lake at dawn, ripples spreading as the hands move"),
        VideoPromptIdea("Motion", "Paper Birds", "Folded paper birds lifting off a desk and circling upward through soft window light"),
        VideoPromptIdea("Motion", "Ink Bloom", "Black ink blooming in clear water in slow motion, elegant swirling forms"),
    )
}
