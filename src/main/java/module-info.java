/**
 * DexterCopy - high-throughput copy / move utility.
 *
 * <p>{@code javafx.controls} brings in {@code javafx.graphics} (stage, scene,
 * animation) transitively; {@code java.desktop} is needed for the "open
 * destination" action.</p>
 */
module cm.odigital.dextercopy {
    requires javafx.controls;
    requires java.desktop;

    exports cm.odigital.dextercopy;
}
