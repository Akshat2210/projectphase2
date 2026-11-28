package utils;

import javax.swing.*;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Vector;

public class LogUtils {
    /** Writes the same complete trace as printStackTrace(), grouped by the source file calling logError. */
    public static synchronized void logError(Exception exception) {
        if (exception == null) return;
        try {
            StackTraceElement source = StackWalker.getInstance().walk(frames -> frames
                    .filter(frame -> !frame.getClassName().equals(LogUtils.class.getName()))
                    .findFirst().map(StackWalker.StackFrame::toStackTraceElement).orElse(null));
            String className = source == null ? "unknown.Unknown" : source.getClassName();
            int separator = className.lastIndexOf('.');
            String packageName = separator < 0 ? "" : className.substring(0, separator);
            String filename = source == null ? "Unknown" : source.getFileName();
            if (filename == null || filename.isBlank()) filename = className.substring(separator + 1).split("\\$")[0];
            if (filename.endsWith(".java")) filename = filename.substring(0, filename.length() - 5);
            String exceptionName = exception.getClass().getSimpleName();
            if (exceptionName.isBlank()) exceptionName = "Exception";
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss_SSSSSSSSS"));
            java.nio.file.Path directory = java.nio.file.Path.of("logs", "exceptionLogs");
            // Source names normally contain Java identifiers; sanitize before using them as paths.
            String[] folders = (packageName.isEmpty() ? filename : packageName + "." + filename).split("\\.");
            for (String folder : folders) {
                String safe = folder.replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_").replaceAll("[. ]+$", "_");
                if (safe.isBlank()) safe = "unknown";
                if (safe.matches("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")) safe = "_" + safe;
                directory = directory.resolve(safe);
            }
            exceptionName = exceptionName.replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_");
            java.nio.file.Path file = directory.resolve(timestamp + "_" + exceptionName + ".log");
            java.nio.file.Files.createDirectories(directory);
            try (java.io.PrintWriter writer = new java.io.PrintWriter(java.nio.file.Files.newBufferedWriter(file,
                    java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND))) {
                exception.printStackTrace(writer);
                if (writer.checkError()) throw new IOException("Could not write the complete exception trace.");
            }
        } catch (Exception e) {
            // Never log a logging failure through this method: that would recurse.
            System.err.println("Couldn't log error: " + e.getMessage());
            if (!java.awt.GraphicsEnvironment.isHeadless()) {
                // Show the warning after releasing the logger lock, including for background callers.
                SwingUtilities.invokeLater(() -> {
                    try {
                        JOptionPane.showMessageDialog(null, "Couldn't log error", "Logging failed", JOptionPane.ERROR_MESSAGE);
                    } catch (Exception dialogFailure) {
                        System.err.println("Could not display logging warning: " + dialogFailure.getMessage());
                    }
                });
            }
        }
    }

    static void main() {
    }

    //----------------------------------orderslips logigin class-------w----------------------------------------
    public static int generateVectorLog(Vector<Vector> vector, String title)
    {
        String date=LocalDateTime       .now().format(DateTimeFormatter.ofPattern("dd_MM_yyyy_HH_mm_ss"));
        File file=new File("src/logs/"+title+"_"+date+".logs");
        try {
            java.nio.file.Files.createDirectories(file.toPath().getParent());
        } catch (IOException | SecurityException e) {
            utils.LogUtils.logError(e);
            e.printStackTrace();
            return CONSTANTS.FAIL_CODE;
        }
        try(FileWriter fileWriter=new FileWriter(file);
        BufferedWriter bufferedWriter=new BufferedWriter(fileWriter);
        ){
            for(int i=0;i<vector.size();i++){
                for(int j=0;j<vector.get(i).size();j++){
                    bufferedWriter.write(vector.get(i).get(j)+",");
                }
                bufferedWriter.write("\n");
            }
            System.out.println("orderslip logged succesfully");
            return CONSTANTS.SUCCESS_CODE;
        } catch (IOException | SecurityException e) {
            utils.LogUtils.logError(e);
            e.printStackTrace();
            return (CONSTANTS.FAIL_CODE);
        }
    }
    public static String generateInventorySnapShot(String status, String date) {
        java.time.format.DateTimeFormatter dateTimeFormatter = DateTimeFormatter.ofPattern("dd_MM_yy_HH_mm_ss");
        String now;
        now = date.isEmpty() ? LocalDateTime.now().format(dateTimeFormatter) : date;
        try (Connection con = UtilityMethods.createConnection();
             PreparedStatement preparedStatement = con.prepareStatement("select * from " + DBStructure.INVENTORY_TABLE);) {
            File file = new File("src/logs/inventory_" + status + "_" + now + ".logs");
            java.nio.file.Files.createDirectories(file.toPath().getParent());
            if (!file.exists()) {
                file.createNewFile();
            }

            try (FileWriter fileWriter = new FileWriter(file);
                 BufferedWriter bufferedWriter = new BufferedWriter(fileWriter);
            ) {
                try (ResultSet resultSet = preparedStatement.executeQuery()) {
                    while (resultSet.next()) {
                        bufferedWriter.write(resultSet.getString(1) + ", " + resultSet.getString(2) + ", " + resultSet.getString(3) + ", " + "\n");
                    }
                }
            }
            return now;
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(null, "could not create snapshot", "Error", JOptionPane.ERROR_MESSAGE);
//            throw new RuntimeException(e);
            e.printStackTrace();
            return String.valueOf(CONSTANTS.SQL_ERROR);
        } catch (IOException | SecurityException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(null, "could not create snapshot", "Error", JOptionPane.ERROR_MESSAGE);
            e.printStackTrace();
            return String.valueOf(CONSTANTS.FAIL_CODE);
        }
    }

}
