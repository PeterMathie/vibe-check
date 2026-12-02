import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.imageio.ImageIO;

public class RenderLauncherIcons {
    public static void main(String[] args) throws IOException {
        Path root = Path.of("").toAbsolutePath();
        Path source = root.resolve("docs/artwork/launcher-icon.svg");
        if (!Files.isRegularFile(source) || !Files.isDirectory(root.resolve("app/src/main/res"))) {
            throw new IOException("Run from the Vibe Check repository root");
        }
        Map<String, Integer> sizes = new LinkedHashMap<>();
        sizes.put("drawable-nodpi/ic_launcher_foreground.png", 432);
        sizes.put("drawable-nodpi/ic_launcher_monochrome.png", 432);
        String[] densities = {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
        int[] pixels = {48, 72, 96, 144, 192};
        for (int i = 0; i < densities.length; i++) {
            sizes.put("mipmap-" + densities[i] + "/ic_launcher.png", pixels[i]);
            sizes.put("mipmap-" + densities[i] + "/ic_launcher_round.png", pixels[i]);
        }
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String route = exchange.getRequestURI().getPath();
            if (exchange.getRequestMethod().equals("GET") && (route.equals("/") || route.equals("/icon.svg"))) {
                byte[] body = route.equals("/") ? PAGE.getBytes(StandardCharsets.UTF_8) : Files.readAllBytes(source);
                exchange.getResponseHeaders().set("Content-Type",
                        route.equals("/") ? "text/html; charset=utf-8" : "image/svg+xml");
                exchange.getResponseHeaders().set("Cache-Control", "no-store");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } else if (route.startsWith("/assets/") && exchange.getRequestMethod().equals("POST")) {
                String name = route.substring("/assets/".length());
                Integer size = sizes.get(name);
                String origin = exchange.getRequestHeaders().getFirst("Origin");
                String expectedOrigin = "http://127.0.0.1:" + server.getAddress().getPort();
                byte[] body = exchange.getRequestBody().readNBytes(1_048_577);
                boolean png = size != null && body.length >= 24 && body.length <= 1_048_576
                        && body[0] == (byte) 0x89 && body[1] == 'P' && body[2] == 'N' && body[3] == 'G'
                        && ByteBuffer.wrap(body, 16, 8).getInt() == size
                        && ByteBuffer.wrap(body, 20, 4).getInt() == size;
                BufferedImage image = png
                        ? ImageIO.read(new ByteArrayInputStream(body)) : null;
                if (size == null || !expectedOrigin.equals(origin) || image == null
                        || image.getWidth() != size || image.getHeight() != size) {
                    exchange.sendResponseHeaders(400, -1);
                } else {
                    Files.write(root.resolve("app/src/main/res").resolve(name), body);
                    System.out.println("Rendered " + name + " (" + size + "x" + size + ")");
                    exchange.sendResponseHeaders(204, -1);
                }
            } else {
                exchange.sendResponseHeaders(404, -1);
            }
            exchange.close();
        });
        server.start();
        System.out.println("Open http://127.0.0.1:" + server.getAddress().getPort()
                + " and click Generate Android icons. Stop with Ctrl+C when complete.");
    }

    private static final String PAGE = """
            <!doctype html>
            <html lang="en">
            <meta charset="utf-8">
            <title>Vibe Check launcher artwork</title>
            <style>
              body { background: #141922; color: #fff; font: 16px system-ui; padding: 24px; }
              img { display: block; width: 288px; height: 288px; margin: 20px 0; }
              button { padding: 12px 20px; font: inherit; }
            </style>
            <h1>Flat Vibe Check launcher icon</h1>
            <p>Edit <code>docs/artwork/launcher-icon.svg</code>, then regenerate every Android variant.</p>
            <img src="/icon.svg" alt="Original Vibe Check heart-and-brain artwork in flat colours without glow">
            <button id="generate">Generate Android icons</button>
            <p id="status" role="status">Ready.</p>
            <script>
            async function rasterize(source, size, mode) {
              const svgDocument = new DOMParser().parseFromString(source, "image/svg+xml");
              if (svgDocument.querySelector("parsererror")) throw new Error("Invalid launcher SVG");
              const svg = svgDocument.documentElement;
              svg.setAttribute("width", size * 4);
              svg.setAttribute("height", size * 4);
              if (mode === "foreground" || mode === "monochrome") {
                svgDocument.getElementById("background").remove();
                svg.setAttribute("viewBox", "-36 -36 504 504");
              }
              if (mode === "monochrome") {
                svgDocument.querySelectorAll("#ring path").forEach(arc => {
                  arc.setAttribute("fill", "white");
                });
                svgDocument.getElementById("heart").setAttribute("fill", "white");
                svgDocument.getElementById("brain").setAttribute("fill", "white");
              }
              if (mode === "round") {
                const circle = svgDocument.createElementNS("http://www.w3.org/2000/svg", "circle");
                circle.setAttribute("cx", "216");
                circle.setAttribute("cy", "216");
                circle.setAttribute("r", "192");
                circle.setAttribute("fill", svgDocument.getElementById("background").getAttribute("fill"));
                svgDocument.getElementById("background").replaceWith(circle);
              }
              const url = URL.createObjectURL(new Blob([new XMLSerializer().serializeToString(svg)],
                                                      { type: "image/svg+xml" }));
              try {
                const image = new Image();
                await new Promise((resolve, reject) => {
                  image.onload = resolve;
                  image.onerror = () => reject(new Error("Could not render launcher SVG"));
                  image.src = url;
                });
                const canvas = document.createElement("canvas");
                canvas.width = canvas.height = size;
                const context = canvas.getContext("2d");
                context.imageSmoothingQuality = "high";
                context.drawImage(image, 0, 0, size, size);
                return await new Promise((resolve, reject) => canvas.toBlob(
                  blob => blob ? resolve(blob) : reject(new Error("Could not encode launcher PNG")), "image/png"));
              } finally {
                URL.revokeObjectURL(url);
              }
            }
            async function generate() {
              const response = await fetch("/icon.svg");
              if (!response.ok) throw new Error("Could not load launcher SVG");
              const source = await response.text();
              const assets = [
                ["drawable-nodpi/ic_launcher_foreground.png", 432, "foreground"],
                ["drawable-nodpi/ic_launcher_monochrome.png", 432, "monochrome"],
              ];
              ["mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"].forEach((density, index) => {
                const size = [48, 72, 96, 144, 192][index];
                assets.push([`mipmap-${density}/ic_launcher.png`, size, "legacy"],
                            [`mipmap-${density}/ic_launcher_round.png`, size, "round"]);
              });
              for (const [name, size, mode] of assets) {
                const result = await fetch("/assets/" + name,
                  { method: "POST", body: await rasterize(source, size, mode) });
                if (!result.ok) throw new Error("Could not save " + name + ": HTTP " + result.status);
              }
              return assets.length;
            }
            document.getElementById("generate").onclick = async () => {
              const button = document.getElementById("generate");
              button.disabled = true;
              document.getElementById("status").textContent = "Rendering...";
              try {
                const count = await generate();
                document.getElementById("status").textContent = `Generated all ${count} Android icons.`;
              } catch (error) {
                document.getElementById("status").textContent = "Failed: " + error.message;
                console.error(error);
              } finally {
                button.disabled = false;
              }
            };
            </script>
            </html>
            """;
}
