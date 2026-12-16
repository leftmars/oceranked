/*
 * OCE Ranked, created by uumarlow.
 * Copyright (c) 2026 uumarlow. All rights reserved. See LICENSE.
 */
package com.oceranked;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import org.jetbrains.annotations.Nullable;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * The menu background: the animated underwater scene by default, or the player's own image or GIF.
 *
 * A custom image keeps its full quality. The chosen file is copied as-is next to the config, so it survives restarts.
 * A still image is drawn at the window's exact pixel size: it's cropped to the window's shape (never stretched) and
 * resampled once with a high-quality filter whenever the window size changes, so it's never blurred or blocky.
 * GIFs play with their own frame timings; very large ones are scaled down so they fit in memory.
 */
public final class Background {
    private Background() {}

    private static final Identifier DEFAULT = OceRankedClient.id("textures/gui/bg/default.png");
    private static final Identifier DEFAULT_TEX = OceRankedClient.id("bg_default");
    private static final int MAX_STILL = 3840;           // longest side kept for still images
    private static final int MAX_GIF = 1280;             // longest side for GIF frames
    private static final long GIF_PIXEL_BUDGET = 40_000_000L;

    private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("oceranked");

    /** A texture registered with the game, with its pixel size. */
    public record Image(Identifier id, int width, int height) {}

    private static Image defaultImage;
    private static int counter;

    // ------------------------------------------------------------------ a decoded background

    /** A still image (with its full-resolution source kept for refitting) or a GIF's frames. */
    public static final class Loaded {
        final List<Image> frames;
        final int[] delays;
        final int total;
        @Nullable final BufferedImage still;
        public final int sourceWidth, sourceHeight;
        @Nullable private Image fitted;
        private int fitW, fitH;
        private boolean fitting;

        Loaded(List<Image> frames, int[] delays, @Nullable BufferedImage still, int sw, int sh) {
            this.frames = frames;
            this.delays = delays;
            int t = 0;
            for (int d : delays) t += d;
            this.total = Math.max(1, t);
            this.still = still;
            this.sourceWidth = sw;
            this.sourceHeight = sh;
        }

        public boolean animated() {
            return frames.size() > 1;
        }

        /** The frame to show now. */
        public Image frame() {
            if (frames.size() == 1) return frames.get(0);
            long t = Util.getMeasuringTimeMs() % total;
            for (int i = 0; i < frames.size(); i++) {
                t -= delays[i];
                if (t < 0) return frames.get(i);
            }
            return frames.get(frames.size() - 1);
        }

        void destroy() {
            var tm = MinecraftClient.getInstance().getTextureManager();
            for (Image f : frames) tm.destroyTexture(f.id());
            if (fitted != null) tm.destroyTexture(fitted.id());
        }

        /** Draws over the whole window: pixel-exact for stills (once fitted), cover-scaled for GIFs. */
        void drawFull(DrawContext ctx, int w, int h) {
            if (still != null) {
                var win = MinecraftClient.getInstance().getWindow();
                int fw = win.getFramebufferWidth(), fh = win.getFramebufferHeight();
                if (fitted != null && fitW == fw && fitH == fh) {
                    ctx.drawTexture(RenderPipelines.GUI_TEXTURED, fitted.id(), 0, 0, 0, 0, w, h, fw, fh, fw, fh);
                    return;
                }
                if (!fitting && fw > 0 && fh > 0) fit(fw, fh);
            }
            cover(ctx, frame(), 0, 0, w, h);
        }

        /** Crops the source to the window's shape and resamples it to the window's pixel size (off the render thread). */
        private void fit(int fw, int fh) {
            fitting = true;
            BufferedImage src = still;
            com.oceranked.net.Live.IO.execute(() -> {
                NativeImage img = null;
                try {
                    double s = Math.max((double) fw / src.getWidth(), (double) fh / src.getHeight());
                    int cw = (int) Math.min(src.getWidth(), Math.round(fw / s)), ch = (int) Math.min(src.getHeight(), Math.round(fh / s));
                    BufferedImage crop = src.getSubimage((src.getWidth() - cw) / 2, (src.getHeight() - ch) / 2, cw, ch);
                    img = toNative(resample(crop, fw, fh));
                } catch (Throwable t) {
                    OceRankedClient.LOG.warn("Couldn't fit the background", t);
                }
                NativeImage done = img;
                MinecraftClient.getInstance().execute(() -> {
                    fitting = false;
                    if (done == null) return;
                    if (fitted != null) MinecraftClient.getInstance().getTextureManager().destroyTexture(fitted.id());
                    fitted = register(nextId(), done);
                    fitW = fw;
                    fitH = fh;
                });
            });
        }
    }

    private static Loaded custom;
    private static boolean customRequested;

    // ------------------------------------------------------------------ drawing

    public static void render(DrawContext ctx, int w, int h) {
        Loaded c = custom();
        if (c == null) {
            AnimatedBackground.render(ctx, 0, 0, w, h);
            return;
        }
        c.drawFull(ctx, w, h);
        // A light scrim keeps text readable on any picture without hiding it.
        ctx.fill(0, 0, w, h, 0x400B0F14);
    }

    /** Draws an image to fill the box completely, cropping the overflow evenly (CSS "object-fit: cover"). */
    public static void cover(DrawContext ctx, Image img, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) return;
        float scale = Math.max((float) w / img.width(), (float) h / img.height());
        int rw = Math.max(1, Math.min(img.width(), Math.round(w / scale)));
        int rh = Math.max(1, Math.min(img.height(), Math.round(h / scale)));
        int u = (img.width() - rw) / 2, v = (img.height() - rh) / 2;
        ctx.drawTexture(RenderPipelines.GUI_TEXTURED, img.id(), x, y, u, v, w, h, rw, rh, img.width(), img.height());
    }

    /** The applied custom background, loading it in the background the first time (null until ready, or none). */
    @Nullable
    private static Loaded custom() {
        if (!Config.get().customBackground) return null;
        if (custom == null && !customRequested) {
            customRequested = true;
            Path file = savedFile();
            if (file == null) {
                Config.get().customBackground = false;
                Config.save();
                return null;
            }
            decode(file, (loaded, err) -> {
                if (loaded != null) custom = loaded;
                else {
                    OceRankedClient.LOG.warn("Saved background couldn't be loaded: {}", err);
                    Config.get().customBackground = false;
                    Config.save();
                }
            });
        }
        return custom;
    }

    public static boolean usingCustom() {
        return Config.get().customBackground && (custom != null || savedFile() != null);
    }

    @Nullable
    public static Image customImage() {
        Loaded c = custom();
        return c == null ? null : c.frame();
    }

    public static Image defaultImage() {
        if (defaultImage == null) {
            try (InputStream in = MinecraftClient.getInstance().getResourceManager().open(DEFAULT)) {
                defaultImage = register(DEFAULT_TEX, NativeImage.read(in));
            } catch (Exception e) {
                OceRankedClient.LOG.warn("Couldn't load the chart art", e);
                return null;
            }
        }
        return defaultImage;
    }

    // ------------------------------------------------------------------ choosing an image

    /** A decoded image waiting to be applied (shown in the preview). */
    public record Candidate(Loaded loaded, Path source, String name) {
        public Image image() {
            return loaded.frame();
        }

        public int sourceWidth() {
            return loaded.sourceWidth;
        }

        public int sourceHeight() {
            return loaded.sourceHeight;
        }

        public boolean animated() {
            return loaded.animated();
        }
    }

    /** Decodes a file for the preview. {@code done} gets the candidate, or null and a reason. */
    public static void prepare(Path source, BiConsumer<Candidate, String> done) {
        try {
            if (!Files.isRegularFile(source)) { done.accept(null, "That isn't a file."); return; }
            if (Files.size(source) > 64L * 1024 * 1024) { done.accept(null, "That file is over 64 MB."); return; }
        } catch (Exception e) {
            done.accept(null, "Couldn't open that file.");
            return;
        }
        decode(source, (loaded, err) -> done.accept(loaded == null ? null : new Candidate(loaded, source, source.getFileName().toString()), err));
    }

    /** Makes the previewed image the background: the original file is copied next to the config, untouched. */
    public static boolean apply(Candidate c) {
        try {
            Files.createDirectories(DIR);
            deleteSaved();
            String ext = extension(c.source());
            Files.copy(c.source(), DIR.resolve("background." + ext), StandardCopyOption.REPLACE_EXISTING);
            if (custom != null && custom != c.loaded()) custom.destroy();
            custom = c.loaded();
            customRequested = true;
            Config.get().customBackground = true;
            Config.save();
            return true;
        } catch (Exception e) {
            OceRankedClient.LOG.warn("Couldn't save the background", e);
            return false;
        }
    }

    public static void discard(@Nullable Candidate c) {
        if (c != null && c.loaded() != custom) c.loaded().destroy();
    }

    /** Back to the default background. */
    public static void remove() {
        Config.get().customBackground = false;
        Config.save();
        if (custom != null) custom.destroy();
        custom = null;
        customRequested = false;
        deleteSaved();
    }

    @Nullable
    private static Path savedFile() {
        if (!Files.isDirectory(DIR)) return null;
        try (Stream<Path> s = Files.list(DIR)) {
            return s.filter(p -> p.getFileName().toString().startsWith("background.") && !p.getFileName().toString().contains("preview"))
                    .findFirst().orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    private static void deleteSaved() {
        if (!Files.isDirectory(DIR)) return;
        try (Stream<Path> s = Files.list(DIR)) {
            s.filter(p -> p.getFileName().toString().startsWith("background")).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) { }
            });
        } catch (Exception ignored) { }
    }

    private static String extension(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String e = dot < 0 ? "png" : n.substring(dot + 1);
        return e.matches("[a-z0-9]{1,5}") ? e : "png";
    }

    // ------------------------------------------------------------------ decoding

    /** Reads the file off the render thread, then uploads the textures on it. */
    private static void decode(Path file, BiConsumer<Loaded, String> done) {
        MinecraftClient mc = MinecraftClient.getInstance();
        com.oceranked.net.Live.IO.execute(() -> {
            List<NativeImage> natives = new ArrayList<>();
            int[][] delays = {null};
            BufferedImage[] still = {null};
            int[] size = {0, 0};
            String error = null;
            try {
                List<BufferedImage> frames = new ArrayList<>();
                List<Integer> ds = new ArrayList<>();
                if (!readGif(file, frames, ds, size)) {
                    BufferedImage in = ImageIO.read(file.toFile());
                    if (in == null) throw new IllegalArgumentException("Can't read that file. Use a PNG, JPG or GIF.");
                    size[0] = in.getWidth();
                    size[1] = in.getHeight();
                    frames.add(in);
                    ds.add(1000);
                }
                if (size[0] < 64 || size[1] < 64) throw new IllegalArgumentException("That image is too small (" + size[0] + " x " + size[1] + ").");
                if (frames.size() == 1) {
                    // Still: keep up to 4K for fitting, and make a lighter copy for the preview and first frames.
                    BufferedImage src = scaleToFit(frames.get(0), MAX_STILL);
                    still[0] = src;
                    natives.add(toNative(scaleToFit(src, 1920)));
                } else {
                    double k = Math.min(1.0, (double) MAX_GIF / Math.max(size[0], size[1]));
                    double budget = Math.sqrt(GIF_PIXEL_BUDGET / ((double) size[0] * size[1] * frames.size()));
                    k = Math.min(k, budget);
                    for (BufferedImage f : frames) {
                        int w = Math.max(1, (int) Math.round(f.getWidth() * k)), h = Math.max(1, (int) Math.round(f.getHeight() * k));
                        natives.add(toNative(k < 0.999 ? resample(f, w, h) : f));
                    }
                }
                delays[0] = ds.stream().mapToInt(Integer::intValue).toArray();
            } catch (OutOfMemoryError e) {
                error = "That image is too large.";
            } catch (IllegalArgumentException e) {
                error = e.getMessage();
            } catch (Throwable t) {
                OceRankedClient.LOG.warn("Couldn't read background {}", file, t);
                error = "Couldn't read that image.";
            }
            String err = error;
            mc.execute(() -> {
                if (err != null) {
                    for (NativeImage n : natives) n.close();
                    done.accept(null, err);
                    return;
                }
                List<Image> images = new ArrayList<>();
                for (NativeImage n : natives) images.add(register(nextId(), n));
                done.accept(new Loaded(images, delays[0], still[0], size[0], size[1]), null);
            });
        });
    }

    /** Reads every frame of a GIF, composited like a browser does (offsets, disposal). False if it isn't a GIF. */
    private static boolean readGif(Path file, List<BufferedImage> frames, List<Integer> delays, int[] size) throws Exception {
        try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
            if (in == null) return false;
            var readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return false;
            ImageReader reader = readers.next();
            if (!"gif".equalsIgnoreCase(reader.getFormatName())) return false;
            reader.setInput(in, false);
            int n = reader.getNumImages(true);
            if (n <= 1) return false;
            n = Math.min(n, 600);
            int sw = 0, sh = 0;
            IIOMetadata stream = reader.getStreamMetadata();
            if (stream != null) {
                Node lsd = child(stream.getAsTree("javax_imageio_gif_stream_1.0"), "LogicalScreenDescriptor");
                if (lsd != null) {
                    sw = intAttr(lsd, "logicalScreenWidth", 0);
                    sh = intAttr(lsd, "logicalScreenHeight", 0);
                }
            }
            if (sw <= 0 || sh <= 0) {
                sw = reader.getWidth(0);
                sh = reader.getHeight(0);
            }
            size[0] = sw;
            size[1] = sh;
            BufferedImage canvas = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
            for (int i = 0; i < n; i++) {
                BufferedImage part = reader.read(i);
                Node root = reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                Node desc = child(root, "ImageDescriptor"), gce = child(root, "GraphicControlExtension");
                int x = desc == null ? 0 : intAttr(desc, "imageLeftPosition", 0), y = desc == null ? 0 : intAttr(desc, "imageTopPosition", 0);
                String disposal = gce == null ? "none" : gce.getAttributes().getNamedItem("disposalMethod").getNodeValue();
                int delay = gce == null ? 10 : intAttr(gce, "delayTime", 10);
                BufferedImage before = "restoreToPrevious".equals(disposal) ? copy(canvas) : null;
                Graphics2D g = canvas.createGraphics();
                g.drawImage(part, x, y, null);
                g.dispose();
                frames.add(copy(canvas));
                // Browsers treat very short delays as 100 ms.
                delays.add(delay <= 1 ? 100 : delay * 10);
                if ("restoreToBackgroundColor".equals(disposal)) {
                    Graphics2D c = canvas.createGraphics();
                    c.setComposite(AlphaComposite.Clear);
                    c.fillRect(x, y, part.getWidth(), part.getHeight());
                    c.dispose();
                } else if (before != null) {
                    canvas = before;
                }
            }
            reader.dispose();
            return true;
        }
    }

    @Nullable
    private static Node child(Node n, String name) {
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) if (name.equals(c.getNodeName())) return c;
        return null;
    }

    private static int intAttr(Node n, String name, int def) {
        Node a = n.getAttributes().getNamedItem(name);
        try {
            return a == null ? def : Integer.parseInt(a.getNodeValue());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static BufferedImage copy(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    private static BufferedImage scaleToFit(BufferedImage src, int maxSide) {
        int w = src.getWidth(), h = src.getHeight();
        if (Math.max(w, h) <= maxSide) return src;
        double k = (double) maxSide / Math.max(w, h);
        return resample(src, (int) Math.round(w * k), (int) Math.round(h * k));
    }

    /**
     * High-quality resize: halves with bilinear filtering until close (so nothing is skipped when shrinking a lot), then
     * one bicubic step to the exact size.
     */
    static BufferedImage resample(BufferedImage src, int w, int h) {
        BufferedImage cur = src;
        int cw = src.getWidth(), ch = src.getHeight();
        while (cw / 2 >= w && ch / 2 >= h) {
            cw /= 2;
            ch /= 2;
            cur = draw(cur, cw, ch, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        }
        return draw(cur, w, h, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    }

    private static BufferedImage draw(BufferedImage src, int w, int h, Object interpolation) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /** Copies pixels into a NativeImage (opaque: transparency is shown over the background colour). */
    private static NativeImage toNative(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        NativeImage out = new NativeImage(w, h, false);
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            img.getRGB(0, y, w, 1, row, 0, w);
            for (int x = 0; x < w; x++) {
                int c = row[x];
                int a = (c >>> 24) & 0xFF;
                if (a < 255) {
                    // Blend over the menu's background colour.
                    int r = (((c >> 16) & 0xFF) * a + 0x0B * (255 - a)) / 255;
                    int g = (((c >> 8) & 0xFF) * a + 0x0F * (255 - a)) / 255;
                    int b = ((c & 0xFF) * a + 0x14 * (255 - a)) / 255;
                    c = 0xFF000000 | (r << 16) | (g << 8) | b;
                }
                out.setColorArgb(x, y, c);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ textures

    private static Identifier nextId() {
        return OceRankedClient.id("bg_img_" + (counter++));
    }

    /** Registers a generated image as a smoothly filtered texture. */
    public static void registerSmooth(Identifier id, NativeImage image) {
        MinecraftClient.getInstance().getTextureManager().registerTexture(id, new Smooth(id, image));
    }

    private static Image register(Identifier id, NativeImage image) {
        int w = image.getWidth(), h = image.getHeight();
        registerSmooth(id, image);
        return new Image(id, w, h);
    }

    /** A dynamic texture sampled with linear filtering, so photos scale smoothly. */
    private static final class Smooth extends NativeImageBackedTexture {
        Smooth(Identifier id, NativeImage image) {
            super(id::toString, image);
            this.sampler = RenderSystem.getSamplerCache().get(FilterMode.LINEAR);
        }
    }
}
