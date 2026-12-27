package dev.natsu.intellij

import com.intellij.icons.AllIcons
import com.intellij.openapi.util.IconLoader
import dev.natsu.ide.IdeSymbolKind
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import javax.swing.Icon

object NatsuIcons {
    private val badge: Icon = IconLoader.getIcon("/icons/natsu/badge.svg", NatsuIcons::class.java)

    private val fileIcon: Icon = NatsuSymbolIcon(AllIcons.FileTypes.Any_type, badge)

    private val icons: Map<IdeSymbolKind, Icon> = IdeSymbolKind.values().associateWith { kind ->
        NatsuSymbolIcon(baseFor(kind), badge)
    }

    private val gutterIcons: Map<IdeSymbolKind, Icon> =
        IdeSymbolKind.values().associateWith(::baseFor)

    private val gutterKindIcons: Map<IdeSymbolKind, Icon> =
        gutterIcons.mapValues { (_, icon) -> NatsuScaledIcon(icon, 14) }

    private val filesWithExpose: Map<IdeSymbolKind, Icon> = mapOf(
        IdeSymbolKind.CLASS to NatsuSymbolIcon(custom("class_expose"), badge),
        IdeSymbolKind.TRAIT to NatsuSymbolIcon(custom("trait_expose"), badge),
        IdeSymbolKind.OBJECT to NatsuSymbolIcon(custom("object_expose"), badge),
        IdeSymbolKind.ENUM to NatsuSymbolIcon(custom("enum_expose"), badge),
        IdeSymbolKind.EFFECT to NatsuSymbolIcon(custom("effect_expose"), badge),
    )

    fun forKind(kind: IdeSymbolKind): Icon = icons.getValue(kind)

    fun forFile(): Icon = fileIcon

    fun forFileWithExpose(kind: IdeSymbolKind): Icon = filesWithExpose.getValue(kind)

    fun forGutter(kind: IdeSymbolKind): Icon = gutterIcons.getValue(kind)

    fun forGutterKind(kind: IdeSymbolKind): Icon = gutterKindIcons.getValue(kind)

    private class NatsuScaledIcon(private val base: Icon, private val size: Int) : Icon {
        override fun getIconWidth(): Int = size

        override fun getIconHeight(): Int = size

        override fun paintIcon(component: Component?, g: Graphics, x: Int, y: Int) {
            val graphics = g.create() as Graphics2D
            try {
                graphics.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON,
                )
                graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR,
                )
                graphics.translate(x, y)
                graphics.scale(
                    size.toDouble() / base.iconWidth,
                    size.toDouble() / base.iconHeight,
                )
                base.paintIcon(component, graphics, 0, 0)
            } finally {
                graphics.dispose()
            }
        }
    }

    private fun baseFor(kind: IdeSymbolKind): Icon = when (kind) {
        IdeSymbolKind.NAMESPACE -> AllIcons.Nodes.Package
        IdeSymbolKind.FUNCTION -> AllIcons.Nodes.Function
        IdeSymbolKind.VALUE -> AllIcons.Nodes.Variable
        IdeSymbolKind.CLASS -> AllIcons.Nodes.Class
        IdeSymbolKind.TRAIT -> custom("trait")
        IdeSymbolKind.OBJECT -> custom("object")
        IdeSymbolKind.ENUM -> AllIcons.Nodes.Enum
        IdeSymbolKind.ENUM_CASE -> AllIcons.Nodes.Constant
        IdeSymbolKind.EFFECT -> custom("effect")
        IdeSymbolKind.OPERATION -> AllIcons.Nodes.Method
        IdeSymbolKind.EXPOSE -> custom("expose")
        IdeSymbolKind.TYPE -> AllIcons.Nodes.Type
        IdeSymbolKind.CONSTRUCTOR -> AllIcons.Nodes.Constructor
        IdeSymbolKind.PARAMETER -> AllIcons.Nodes.Parameter
        IdeSymbolKind.LOCAL -> AllIcons.Nodes.Variable
        IdeSymbolKind.FIELD -> AllIcons.Nodes.Field
        IdeSymbolKind.EXTERNAL -> AllIcons.Nodes.Unknown
    }

    private fun custom(name: String): Icon =
        IconLoader.getIcon("/icons/natsu/$name.svg", NatsuIcons::class.java)

    private class NatsuSymbolIcon(private val base: Icon,
                                  private val badge: Icon) : Icon {
        override fun getIconWidth(): Int = base.iconWidth

        override fun getIconHeight(): Int = base.iconHeight

        override fun paintIcon(component: Component?, g: Graphics, x: Int, y: Int) {
            base.paintIcon(component, g, x, y)
            badge.paintIcon(
                component,
                g,
                x + base.iconWidth - badge.iconWidth,
                y + base.iconHeight - badge.iconHeight,
            )
        }
    }
}
