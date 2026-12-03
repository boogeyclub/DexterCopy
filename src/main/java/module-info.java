/**
 * DexterCopy - high-throughput copy / move utility.
 *
 * <p>The module deliberately requires only {@code javafx.controls} and
 * {@code javafx.fxml}: the previous descriptor pulled in a game engine, a
 * charting library and four other UI toolkits that the application never used.</p>
 */
module cm.odigital.dextercopy {
    requires javafx.controls;
    requires javafx.fxml;

    opens cm.odigital.dextercopy to javafx.fxml;
    exports cm.odigital.dextercopy;
}
