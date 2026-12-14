package app.privatediary.ui.components

/** One entry of an [OverflowMenu]. [danger] paints it in the `danger` colour (deleting). */
class MenuEntry(val label: String, val tag: String, val danger: Boolean = false, val onClick: () -> Unit)
