package eu.kanade.tachiyomi.ui.reader.model

class InsertPage(parent: ReaderPage) : ReaderPage(parent.index, parent.url, parent.imageUrl) {

    override var chapter: ReaderChapter = parent.chapter

    // Both halves show the image of the parent.
    override val imageLock = parent.imageLock

    init {
        fullPage = true
        firstHalf = false
        stream = parent.stream
        status = State.READY
    }
}
