package com.sumizuri.app.feature.similar

import com.sumizuri.app.feature.talks.TalksTarget

// Where the titles of the sheet go: the page of one in the library, or a search of the sources by name and kind.
class SimilarOpen(val onOpen: (Long) -> Unit, val onSearch: (String, Int) -> Unit, val onTalks: (TalksTarget) -> Unit)
