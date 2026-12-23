package com.example.demo.controllers;

import com.example.demo.service.ai.AIProvider;
import com.sun.management.OperatingSystemMXBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Controller
@RequestMapping("/admin/research")
public class ResearchController {
    private final AIProvider provider;
    private final Path directory;
    private final JsonMapper json = JsonMapper.builder().build();
    private Hardware cached;
    private long sampled;

    public ResearchController(AIProvider provider, @Value("${app.research.directory:../ai-research/results}") String directory) {
        this.provider = provider;
        // Spring PathEditor treats parent-relative paths as servlet resources under Tomcat.
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    @GetMapping
    public String page(Model model) {
        model.addAttribute("provider", provider.configured() ? provider.model() : "Offline");
        model.addAttribute("ragAdmin", true);
        return "ai-products/research";
    }

    public record Training(String recorded, List<Double> losses, long parameters, int examples,
                           int checks, int correct, double peakMiB) {}
    public record Sample(double ms, int tokens, long durationNs, boolean exact) {}
    public record Run(String model, List<Sample> samples) {}
    public record Comparison(String recorded, List<Run> runs) {}
    public record Report<T>(String source, T data) {}
    public record Reports(Report<Training> training, Report<Comparison> comparison) {}

    @GetMapping("/reports")
    @ResponseBody
    public Reports reports() {
        return new Reports(read("training.json", Training.class), read("comparison.json", Comparison.class));
    }

    private <T> Report<T> read(String file, Class<T> type) {
        Path path = directory.resolve(file);
        boolean example = Files.notExists(path);
        try (var stream = example ? new ClassPathResource("research/" + file).getInputStream() : Files.newInputStream(path)) {
            byte[] bytes = stream.readNBytes(131073);
            if (bytes.length <= 131072) {
                return new Report<>(example ? "Example" : "Local run", json.readValue(bytes, type));
            }
        } catch (IOException | tools.jackson.core.JacksonException ignored) {
            // A damaged local file must never be presented as a successful sample run.
        }
        return new Report<>("Unavailable", null);
    }

    public record Gpu(String name, int load, int used, int total, double temperature) {}
    public record Hardware(long timestamp, int cpu, int threads, long usedMiB, long totalMiB, Gpu gpu) {}

    @GetMapping("/hardware")
    @ResponseBody
    public synchronized Hardware hardware() {
        if (cached != null && System.nanoTime() - sampled < Duration.ofSeconds(2).toNanos()) return cached;
        var os = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
        long total = os.getTotalMemorySize();
        cached = new Hardware(System.currentTimeMillis(), (int) Math.round(os.getCpuLoad() * 100),
                os.getAvailableProcessors(), (total - os.getFreeMemorySize()) >> 20, total >> 20, gpu());
        sampled = System.nanoTime();
        return cached;
    }

    private Gpu gpu() {
        if (!Files.isExecutable(Path.of("/usr/bin/nvidia-smi"))) return null;
        Process process = null;
        try {
            process = new ProcessBuilder("/usr/bin/nvidia-smi", "-i", "0",
                    "--query-gpu=name,utilization.gpu,memory.used,memory.total,temperature.gpu",
                    "--format=csv,noheader,nounits").redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(1200, TimeUnit.MILLISECONDS) || process.exitValue() != 0) return null;
            try (var reader = process.inputReader()) {
                var line = reader.readLine();
                if (line == null) return null;
                var fields = line.split(", *");
                if (fields.length != 5) return null;
                return new Gpu(fields[0], Integer.parseInt(fields[1]), Integer.parseInt(fields[2]),
                        Integer.parseInt(fields[3]), Double.parseDouble(fields[4]));
            }
        } catch (IOException | NumberFormatException | SecurityException ignored) {
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }
}
