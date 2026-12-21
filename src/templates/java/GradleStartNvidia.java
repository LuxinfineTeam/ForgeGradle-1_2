import java.awt.Canvas;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.reflect.Method;
import java.util.Locale;
import javax.swing.Timer;
import net.minecraft.launchwrapper.Launch;

/** Opt-in ForgeGradle development window. Not included in mod artifacts. */
public final class GradleStartNvidia {
    private GradleStartNvidia() {}

    public static void main(String[] args) throws Throwable {
        if (!System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows")
                || GraphicsEnvironment.isHeadless()) {
            throw new IllegalStateException("runClientNvidia requires a Windows desktop.");
        }

        // LWJGL initializes before regular GradleStart's native path setup.
        if (System.getProperty("org.lwjgl.librarypath") == null)
            System.setProperty("org.lwjgl.librarypath", "@@NATIVESDIR@@");
        Class<?> display = Class.forName("org.lwjgl.opengl.Display", false, GradleStartNvidia.class.getClassLoader());
        Method isCreated = display.getMethod("isCreated");
        Canvas canvas = new Canvas();
        Frame[] host = new Frame[1];
        Timer[] reveal = new Timer[1];

        EventQueue.invokeAndWait(() -> {
            Frame frame = new Frame("Minecraft Client (NVIDIA)");
            frame.setAutoRequestFocus(false);
            frame.addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent event) {
                    requestShutdown();
                }
            });
            canvas.setPreferredSize(new Dimension(854, 480));
            frame.add(canvas);
            frame.pack();
            frame.setLocationByPlatform(true);
            host[0] = frame;
            reveal[0] = new Timer(150, event -> {
                try {
                    if (Boolean.TRUE.equals(isCreated.invoke(null))) {
                        ((Timer) event.getSource()).stop();
                        frame.setVisible(true);
                    }
                } catch (ReflectiveOperationException ex) {
                    ((Timer) event.getSource()).stop();
                    throw new IllegalStateException("Cannot check LWJGL display", ex);
                }
            });
        });

        try {
            display.getMethod("setParent", Canvas.class).invoke(null, canvas);
            EventQueue.invokeLater(reveal[0]::start);
            GradleStart.main(args);
        } finally {
            EventQueue.invokeAndWait(() -> {
                reveal[0].stop();
                host[0].dispose();
            });
        }
    }

    private static void requestShutdown() {
        try {
            Class<?> type = Launch.classLoader.loadClass("net.minecraft.client.Minecraft");
            Object client = type.getMethod("getMinecraft").invoke(null);
            if (client == null) return;
            Method shutdown = type.getMethod("shutdown");
            Runnable close = () -> {
                try {
                    shutdown.invoke(client);
                } catch (ReflectiveOperationException ex) {
                    throw new IllegalStateException("Minecraft shutdown failed", ex);
                }
            };
            type.getMethod("func_152344_a", Runnable.class).invoke(client, close);
        } catch (ReflectiveOperationException ex) {
            System.err.println("Could not request normal Minecraft shutdown: " + ex);
        }
    }
}
