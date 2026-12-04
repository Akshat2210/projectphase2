package loginsignup.login.loggedin.billing.newBill;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.LayoutProcessor;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import mainpack.MyClass;
import utils.DBStructure;

import javax.swing.table.DefaultTableModel;
import java.awt.Color;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** A compact chalan: no business name, only item movement/cost information. */
public final class ChalanPdf {
    private ChalanPdf() {
    }

    public static Path saveDraft(DefaultTableModel model, String database, Path dataFolder) throws Exception {
        return saveDraft(model, database, dataFolder, null);
    }

    public static Path saveDraft(DefaultTableModel model, String database, Path dataFolder, Long chalanNumber) throws Exception {
        List<ChalanItem> items = new ArrayList<>();
        for (int row = 0; row < model.getRowCount(); row++) {
            Integer serial = integerValue(model.getValueAt(row, NewBill.SNO_INDEX));
            String itemName = textValue(model.getValueAt(row, NewBill.ITEM_NAME_INDEX));
            if (serial == null || itemName.isEmpty()) continue;
            items.add(new ChalanItem(serial, itemName,
                    perItemBaseCost(decimalValue(model.getValueAt(row, NewBill.PLUSGOLD)),
                            integerValue(model.getValueAt(row, NewBill.QUANTITY_INDEX))),
                    decimalValue(model.getValueAt(row, NewBill.GOLD_WEIGHT_INDEX)),
                    decimalValue(model.getValueAt(row, NewBill.RAW_INDEX)),
                    decimalValue(model.getValueAt(row, NewBill.LABOUR_INDEX))));
        }
        if (items.isEmpty()) throw new IllegalStateException("Add at least one item before printing a chalan.");
        return save(items, chalanNumber == null ? "draft" : "chalan_" + chalanNumber, database, dataFolder, chalanNumber);
    }

    public static Path saveForBill(int billId, String database, Path dataFolder) throws Exception {
        List<ChalanItem> items = new ArrayList<>();
        String query = "SELECT " + DBStructure.BILLDETAILS_SNO + ", "
                + DBStructure.BILLDETAILS_ITEM_NAME + ", "
                + DBStructure.BILLDETAILS_TOTAL_BASE_COSTING + ", "
                + DBStructure.BILLDETAILS_GOLD_PLATING_WEIGHT + ", "
                + DBStructure.BILLDETAILS_RAW_COST + ", "
                + DBStructure.BILLDETAILS_LABOUR_COST + ", " + DBStructure.BILLDETAILS_QUANTITY
                + " FROM " + DBStructure.BILLDETAILS_TABLE
                + " WHERE " + DBStructure.BILLDETAILS_BILL_ID + " = ? ORDER BY " + DBStructure.BILLDETAILS_SNO;
        try (Connection connection = MyClass.createConnection(); PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setInt(1, billId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    items.add(new ChalanItem(rows.getInt(DBStructure.BILLDETAILS_SNO),
                            textValue(rows.getString(DBStructure.BILLDETAILS_ITEM_NAME)),
                            perItemBaseCost(zeroIfNull(rows.getBigDecimal(DBStructure.BILLDETAILS_TOTAL_BASE_COSTING)),
                                    rows.getInt(DBStructure.BILLDETAILS_QUANTITY)),
                            zeroIfNull(rows.getBigDecimal(DBStructure.BILLDETAILS_GOLD_PLATING_WEIGHT)),
                            zeroIfNull(rows.getBigDecimal(DBStructure.BILLDETAILS_RAW_COST)),
                            zeroIfNull(rows.getBigDecimal(DBStructure.BILLDETAILS_LABOUR_COST))));
                }
            }
        }
        if (items.isEmpty()) throw new IllegalStateException("This bill has no items to print on a chalan.");
        return save(items, String.valueOf(billId), database, dataFolder, null);
    }

    private static Path save(List<ChalanItem> items, String documentId, String database, Path dataFolder, Long chalanNumber) throws Exception {
        validateFolderName(database);
        Path directory = dataFolder.toAbsolutePath().normalize().resolve(database).resolve("chalans");
        Files.createDirectories(directory);
        String timestamp = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"))
                .format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS"));
        Path destination = directory.resolve(documentId + "_" + timestamp + ".pdf");
        Path temporary = Files.createTempFile(directory, ".chalan-", ".tmp");
        try {
            render(items, temporary, chalanNumber);
            Files.move(temporary, destination);
            return destination;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void render(List<ChalanItem> items, Path target, Long chalanNumber) throws Exception {
        Document document = new Document(PageSize.A4, 25, 25, 35, 35);
        try (OutputStream output = Files.newOutputStream(target)) {
            PdfWriter.getInstance(document, output);
            document.open();
            try {
                Path fontPath = Paths.get(System.getenv().getOrDefault("WINDIR", "C:\\Windows"), "Fonts", "mangal.ttf");
                if (!Files.isRegularFile(fontPath)) throw new IOException("Mangal font was not found in Windows Fonts.");
                LayoutProcessor.enable();
                BaseFont baseFont = BaseFont.createFont(fontPath.toString(), BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
                float scale = utils.AppSettings.getBillingPdfFontScale();
                Font titleFont = new Font(baseFont, 16 * scale, Font.BOLD, Color.BLACK);
                Font tableFont = new Font(baseFont, 9 * scale, Font.NORMAL, Color.BLACK);
                Font headingFont = new Font(baseFont, 10 * scale, Font.BOLD, Color.BLACK);

                renderCopy(document, items, "CUSTOMER COPY", titleFont, tableFont, headingFont, chalanNumber);
                document.newPage();
                renderCopy(document, items, "OFFICE COPY", titleFont, tableFont, headingFont, chalanNumber);
            } finally {
                document.close();
            }
        }
    }

    private static void renderCopy(Document document, List<ChalanItem> items, String copyLabel,
                                   Font titleFont, Font tableFont, Font headingFont, Long chalanNumber) throws Exception {
        Paragraph label = new Paragraph(copyLabel + (chalanNumber == null ? "" : "   Chalan No: " + chalanNumber
                + "   PENDING SUBMISSION"), tableFont);
        label.setSpacingAfter(8);
        document.add(label);

        Paragraph title = new Paragraph("चालान", titleFont);
        title.setAlignment(Element.ALIGN_CENTER);
        title.setSpacingAfter(14);
        document.add(title);

        addSection(document, items, ChalanSection.RAW_REMAINING, "कच्चे का बाकी", tableFont, headingFont);
        addSection(document, items, ChalanSection.RAW_SETTLED, "कच्चे का जमा", tableFont, headingFont);
        addSection(document, items, ChalanSection.REPAIRING, "रीपेयरिंग", tableFont, headingFont);
    }

    private static void addSection(Document document, List<ChalanItem> items, ChalanSection section,
                                   String sectionTitle, Font tableFont, Font headingFont) throws Exception {
        List<ChalanItem> sectionItems = new ArrayList<>();
        for (ChalanItem item : items) if (sectionFor(item) == section) sectionItems.add(item);
        if (sectionItems.isEmpty()) return;

        Paragraph heading = new Paragraph(sectionTitle, headingFont);
        heading.setSpacingBefore(8);
        heading.setSpacingAfter(5);
        document.add(heading);

        PdfPTable table = new PdfPTable(new float[]{0.75f, 4.7f, 1.35f, 1.7f});
        table.setWidthPercentage(100);
        for (ChalanItem item : sectionItems) {
            addCell(table, String.valueOf(item.serial), tableFont, Element.ALIGN_CENTER);
            addCell(table, item.itemName, tableFont, Element.ALIGN_LEFT);
            addCell(table, billAmount(item.plusGold), tableFont, Element.ALIGN_RIGHT);
            addCell(table, printedNumber(item.goldWeight), tableFont, Element.ALIGN_RIGHT);
        }
        document.add(table);
    }

    private static ChalanSection sectionFor(ChalanItem item) {
        if (item.rawCost.signum() != 0) return ChalanSection.RAW_REMAINING;
        if (item.labourCost.signum() != 0) return ChalanSection.RAW_SETTLED;
        return ChalanSection.REPAIRING;
    }

    private static void addCell(PdfPTable table, String value, Font font, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(value, font));
        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPadding(5f);
        table.addCell(cell);
    }

    private static String billAmount(BigDecimal value) {
        return printedNumber(value).replace('.', '=');
    }

    /** The stored +G is for the entire row; chalans show the base cost of one piece. */
    private static BigDecimal perItemBaseCost(BigDecimal rowBaseCost, Integer quantity) {
        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("Enter a whole quantity greater than zero before printing a chalan.");
        }
        return rowBaseCost.divide(BigDecimal.valueOf(quantity), 2, RoundingMode.HALF_UP);
    }

    private static String printedNumber(BigDecimal value) {
        return zeroIfNull(value).toPlainString();
    }

    private static BigDecimal decimalValue(Object value) {
        if (value == null || value.toString().trim().isEmpty()) return BigDecimal.ZERO;
        try {
            return new BigDecimal(value.toString().trim());
        } catch (NumberFormatException ignored) {
            return BigDecimal.ZERO;
        }
    }

    private static Integer integerValue(Object value) {
        if (value == null || value.toString().trim().isEmpty()) return null;
        try {
            return Integer.valueOf(value.toString().trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String textValue(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static void validateFolderName(String database) throws IOException {
        if (database == null || database.isBlank() || database.equals(".") || database.equals("..")
                || database.matches(".*[<>:\"/\\\\|?*\\p{Cntrl}].*") || database.endsWith(" ") || database.endsWith(".")) {
            throw new IOException("The database name cannot be used as a Windows folder name.");
        }
    }

    private enum ChalanSection {
        RAW_REMAINING, RAW_SETTLED, REPAIRING
    }

    private static final class ChalanItem {
        private final int serial;
        private final String itemName;
        private final BigDecimal plusGold;
        private final BigDecimal goldWeight;
        private final BigDecimal rawCost;
        private final BigDecimal labourCost;

        private ChalanItem(int serial, String itemName, BigDecimal plusGold, BigDecimal goldWeight,
                           BigDecimal rawCost, BigDecimal labourCost) {
            this.serial = serial;
            this.itemName = itemName;
            this.plusGold = plusGold;
            this.goldWeight = goldWeight;
            this.rawCost = rawCost;
            this.labourCost = labourCost;
        }
    }
}
