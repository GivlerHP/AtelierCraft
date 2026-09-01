package ru.givler.ateliercraft.editor.rip.debug;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.Date;

/** Persistent per-RIP diagnostic trace. Safe to call from capture code. */
public final class RipDebug implements AutoCloseable {
    private static final ThreadLocal<RipDebug> CURRENT = new ThreadLocal<RipDebug>();
    private final File file;
    private final Writer out;
    private final long started = System.currentTimeMillis();
    private boolean closed;

    private RipDebug(File file, Writer out) {
        this.file = file;
        this.out = out;
    }

    public static RipDebug begin(File mcDir, String source, String target) throws Exception {
        File dir = new File(mcDir, "ateliercraft/rips/debug");
        if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Cannot create RIP debug dir: " + dir);
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS").format(new Date());
        String clean = sanitize(target);
        File f = new File(dir, stamp + "_" + clean + ".log");
        Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
        RipDebug d = new RipDebug(f, w);
        CURRENT.set(d);
        d.line("AtelierCraft RIP Diagnostic v2.8.0");
        d.kv("started", new Date().toString());
        d.kv("source", source);
        d.kv("target", target);
        d.kv("java.version", System.getProperty("java.version"));
        d.kv("java.vendor", System.getProperty("java.vendor"));
        d.kv("os", System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch"));
        d.kv("mcDir", mcDir.getAbsolutePath());
        System.out.println("[AtelierCraft RIPDBG] begin: " + f.getAbsolutePath());
        return d;
    }

    public static RipDebug current() { return CURRENT.get(); }
    public static void log(String text) { RipDebug d=CURRENT.get(); if(d!=null)d.line(text); }
    public static void log(String key, Object value) { RipDebug d=CURRENT.get(); if(d!=null)d.kv(key,value); }
    public static void error(String stage, Throwable t) { RipDebug d=CURRENT.get(); if(d!=null)d.throwable(stage,t); }

    public File getFile() { return file; }

    public synchronized void section(String name) { line(""); line("=== " + name + " ==="); }
    public synchronized void kv(String key, Object value) { line(key + " = " + String.valueOf(value)); }
    public synchronized void line(String text) {
        if (closed) return;
        try { out.write(text); out.write("\n"); out.flush(); } catch (Throwable ignored) {}
    }
    public synchronized void throwable(String stage, Throwable t) {
        line("!! ERROR @ " + stage + " : " + t);
        try {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            line(sw.toString());
        } catch (Throwable ignored) {}
    }
    public synchronized void flush() { try { out.flush(); } catch(Throwable ignored){} }

    public synchronized void snapshotTo(File dest) throws Exception {
        out.flush();
        InputStream in=new FileInputStream(file); OutputStream o=new FileOutputStream(dest);
        try { byte[] b=new byte[8192]; int n; while((n=in.read(b))>0)o.write(b,0,n); }
        finally { try{in.close();}finally{o.close();} }
    }

    @Override public synchronized void close() {
        if (closed) return;
        line("");
        kv("duration_ms", Long.valueOf(System.currentTimeMillis()-started));
        line("=== END ===");
        try { out.flush(); out.close(); } catch(Throwable ignored){}
        closed = true;
        CURRENT.remove();
        System.out.println("[AtelierCraft RIPDBG] report: " + file.getAbsolutePath() + " (" + file.length() + " bytes)");
    }

    private static String sanitize(String s) {
        if (s == null || s.length()==0) return "rip";
        return s.replace(':','_').replace('/','_').replace('\\','_').replaceAll("[^a-zA-Z0-9._-]","_");
    }
}
