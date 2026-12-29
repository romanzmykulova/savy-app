package im.savy.app

private val faces = longArrayOf(0xFF2563EB, 0xFF7C3AED, 0xFFBE185D, 0xFFB45309, 0xFF15803D, 0xFF0F766E, 0xFF0369A1, 0xFF9333EA, 0xFFB91C1C, 0xFF4D7C0F)

/** The colour (ARGB) under somebody's letters: the same one in the app and in a notice. */
fun faceColour(id: Int): Long = faces[id.mod(faces.size)]
