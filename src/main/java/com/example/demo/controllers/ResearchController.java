package com.example.demo.controllers;

import com.example.demo.service.TrainingReport;

import com.example.demo.service.ai.ProviderSelection;
import com.example.demo.service.ai.OllamaAIProvider;
import org.springframework.web.client.RestClientException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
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
    private final ProviderSelection selection;
    private final Path directory;
    private final JsonMapper json = JsonMapper.builder().build();
    private Hardware cached;
    private long sampled;

    public ResearchController(ProviderSelection selection, @Value("${app.research.directory:../ai-research/results}") String directory) {
        this.selection = selection;
        // Spring PathEditor treats parent-relative paths as servlet resources under Tomcat.
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    @GetMapping
    public String page(Model model) {
        var current = selection.current();
        var provider = current.provider();
        model.addAttribute("serverStatus", selection.serverStatus(current));
        model.addAttribute("options", selection.options());
        model.addAttribute("usageModels", selection.options().stream()
                .filter(o -> o.id().equals("ollama") || o.id().equals("cloud"))
                .map(o -> (o.id().equals("ollama") ? "Ollama · " : "Cloud · ") + o.provider().model())
                .toList());
        model.addAttribute("activeId", current.option().id());
        if (provider instanceof OllamaAIProvider ollama) {
            try {
                model.addAttribute("installedModels", ollama.installedModels());
            } catch (RestClientException unavailable) {
                model.addAttribute("registryOffline", true);
            }
        }
        model.addAttribute("provider", provider.configured() ? provider.model() : "Offline");
        model.addAttribute("ragAdmin", true);
        return "ai-products/research";
    }

    @PostMapping("/provider")
    public String changeProvider(@RequestParam String id,
                                 @RequestParam(defaultValue = "false") boolean confirmCloud,
                                 RedirectAttributes redirect) {
        if ("cloud".equals(id) && !confirmCloud) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            boolean changed = selection.select(id);
            redirect.addFlashAttribute("modelNotice", changed
                    ? "Provider selected. Reload open chat pages before sending a new question."
                    : "Provider or model unavailable. Check the configured model and try again.");
        } catch (RestClientException | IllegalStateException unavailable) {
            org.slf4j.LoggerFactory.getLogger(ResearchController.class).warn("Provider startup failed", unavailable);
            redirect.addFlashAttribute("modelNotice", "Provider unavailable. Selection unchanged. Check the local server logs.");
        }
        return "redirect:/admin/research";
    }

    @PostMapping("/model")
    public String changeModel(@RequestParam String model, RedirectAttributes redirect) {
        if (!(selection.current().provider() instanceof OllamaAIProvider ollama)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        try {
            if (!ollama.select(model)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            redirect.addFlashAttribute("modelNotice", "Model selected for new requests: " + model);
        } catch (RestClientException unavailable) {
            redirect.addFlashAttribute("modelNotice", "Cannot reach Ollama. The active model was not changed.");
        }
        return "redirect:/admin/research";
    }

    public record Sample(double ms, int tokens, long durationNs, boolean exact) {}
    public record Run(String model, List<Sample> samples) {}
    public record Comparison(String recorded, List<Run> runs) {}
    public record Report<T>(String source, T data) {}
    public record Reports(Report<TrainingReport> training, Report<Comparison> comparison) {}

    @GetMapping("/reports")
    @ResponseBody
    public Reports reports() {
        return new Reports(read("training.json", TrainingReport.class), read("comparison.json", Comparison.class));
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
