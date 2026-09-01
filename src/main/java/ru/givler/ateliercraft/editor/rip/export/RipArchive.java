package ru.givler.ateliercraft.editor.rip.export;

import ru.givler.ateliercraft.editor.rip.capture.TextureCapture;

import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.awt.Desktop;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class RipArchive {
    private RipArchive() {}

    public static File zip(File workDir, File bbmodel, File infoFile,
                           Map<Integer, TextureCapture.TextureInfo> textures, File output) throws Exception {
        ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(output));
        try {
            add(zip, bbmodel, bbmodel.getName());
            add(zip, infoFile, infoFile.getName());
            File debug = new File(workDir, "rip_debug.txt");
            if (debug.isFile()) add(zip, debug, debug.getName());
            for (TextureCapture.TextureInfo info : textures.values()) add(zip, info.file, "textures/" + info.fileName);
        } finally { zip.close(); }
        return output;
    }

    private static void add(ZipOutputStream zip, File file, String name) throws IOException {
        ZipEntry e = new ZipEntry(name.replace('\\','/'));
        zip.putNextEntry(e);
        FileInputStream in = new FileInputStream(file);
        try { byte[] buf=new byte[8192]; int n; while((n=in.read(buf))>=0) zip.write(buf,0,n); }
        finally { in.close(); }
        zip.closeEntry();
    }

    /**
     * Copies ONLY the ZIP file to the OS clipboard.
     *
     * Do not combine imageFlavor with javaFileListFlavor here: on Windows/JRE 8
     * some clipboard consumers (notably Explorer in modded/OptiFine sessions) can
     * negotiate the image native flavor first and the file drop never becomes
     * pasteable. Texture copying has its own TEX action, so RIP is deliberately
     * a pure file-copy operation.
     */
    public static void copyToClipboard(File zipFile, Map<Integer, TextureCapture.TextureInfo> textures) throws Exception {
        copyFileToClipboard(zipFile);
    }

    public static void copyFileToClipboard(File source) throws Exception {
        if (source == null) throw new IOException("Missing RIP archive");
        File file = source.getCanonicalFile();
        if (!file.isFile()) throw new IOException("RIP archive does not exist: " + file);
        if (file.length() <= 0L) throw new IOException("RIP archive is empty: " + file);

        final java.awt.datatransfer.Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
        final FileListTransferable payload = new FileListTransferable(file);

        // Windows clipboard may be temporarily locked by another process. Retry
        // briefly instead of reporting success when Explorer cannot receive it.
        IllegalStateException busy = null;
        for (int attempt = 0; attempt < 8; attempt++) {
            try {
                clipboard.setContents(payload, null);
                busy = null;
                break;
            } catch (IllegalStateException ex) {
                busy = ex;
                try { Thread.sleep(25L); } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw interrupted;
                }
            }
        }
        if (busy != null) throw busy;

        // Verify the Java/native bridge still exposes a file-list flavor after
        // setContents(). This catches false-positive "copied" states.
        if (!clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
            throw new IOException("System clipboard rejected javaFileListFlavor for " + file);
        }
        Object data = clipboard.getData(DataFlavor.javaFileListFlavor);
        if (!(data instanceof List) || ((List) data).isEmpty()) {
            throw new IOException("System clipboard returned an empty file list for " + file);
        }

        boolean nativeDrop = true;
        if (isWindows()) {
            nativeDrop = copyWindowsFileDrop(file);
        }

        System.out.println("[AtelierCraft RIP] ZIP saved: " + file.getAbsolutePath() + " (" + file.length() + " bytes)");
        System.out.println("[AtelierCraft RIP] Clipboard file: " + file.getAbsolutePath());
        System.out.println("[AtelierCraft RIP] Windows CF_HDROP: " + (nativeDrop ? "OK" : "FALLBACK_AWT_ONLY"));
    }

    private static boolean isWindows() {
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ENGLISH);
        return os.contains("win");
    }

    /**
     * AWT javaFileListFlavor normally maps to CF_HDROP on Windows, but old JRE 8
     * sessions embedded in games can expose the Java flavor while Explorer still
     * refuses Ctrl+V. Use the Windows Forms FileDropList as a native second pass.
     */
    private static boolean copyWindowsFileDrop(File file) {
        Process process = null;
        try {
            String path = file.getAbsolutePath().replace("'", "''");
            String script =
                    "$ErrorActionPreference='Stop';" +
                    "Add-Type -AssemblyName System.Windows.Forms;" +
                    "$p='" + path + "';" +
                    "$c=New-Object System.Collections.Specialized.StringCollection;" +
                    "[void]$c.Add($p);" +
                    "[System.Windows.Forms.Clipboard]::SetFileDropList($c);" +
                    "$r=[System.Windows.Forms.Clipboard]::GetFileDropList();" +
                    "if($r.Count -lt 1 -or $r[0] -ne $p){exit 9}";
            process = new ProcessBuilder(
                    "powershell.exe", "-NoProfile", "-NonInteractive", "-STA",
                    "-ExecutionPolicy", "Bypass", "-Command", script)
                    .redirectErrorStream(true).start();
            drain(process.getInputStream());
            int code = process.waitFor();
            return code == 0;
        } catch (Throwable error) {
            System.out.println("[AtelierCraft RIP] Native Windows clipboard fallback failed: " + error);
            return false;
        } finally {
            if (process != null) try { process.getInputStream().close(); } catch (Throwable ignored) {}
        }
    }

    private static void drain(InputStream in) throws IOException {
        byte[] buffer = new byte[512];
        while (in.read(buffer) >= 0) { /* discard PowerShell output */ }
    }

    public static void openFolder(File folder) throws Exception {
        if (folder == null) throw new IOException("Missing RIP folder");
        File dir = folder.getCanonicalFile();
        if (!dir.isDirectory()) throw new IOException("RIP folder does not exist: " + dir);

        if (isWindows()) {
            new ProcessBuilder("explorer.exe", dir.getAbsolutePath()).start();
            return;
        }
        if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().open(dir);
            return;
        }
        throw new IOException("Desktop folder opening is not supported");
    }

    private static final class FileListTransferable implements Transferable {
        private final List<File> files;

        FileListTransferable(File file) {
            this.files = Collections.singletonList(file);
        }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[] { DataFlavor.javaFileListFlavor };
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.javaFileListFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
            return files;
        }
    }
}
