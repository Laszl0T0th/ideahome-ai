package com.example.demo.config;

import com.example.demo.models.Product;
import com.example.demo.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.List;

@Component
@ConditionalOnProperty(name = "app.products.seed", havingValue = "true")
@RequiredArgsConstructor
public class ProductDataInitializer implements CommandLineRunner {
    private final ProductRepository repository;

    @Override
    @Transactional
    public void run(String... args) {
        if (repository.count() != 0) return;
        repository.saveAll(List.of(
            item("Philips Hue Smart Lamp", "Adjust brightness and color to match your daily routines.", "59.99", "Lighting", 10, "philips-lampe.png"),
            item("Nest Learning Thermostat", "Learns your heating schedule to help reduce energy use.", "249.99", "Thermostats", 15, "nestThermostat.png"),
            item("Ecobee Smart Thermostat", "Uses room temperature readings to optimize energy use.", "229.99", "Thermostats", 34, "ecobee-premium-smart-thermostat.jpg"),
            item("Amazon Echo (Alexa)", "Control smart home devices with voice commands.", "99.99", "Home hubs", 21, "amazonAlexa.jpg"),
            item("Google Nest Hub", "Monitor energy use and explore recommendations.", "89.99", "Home hubs", 97, "googleNest.jpg"),
            item("LIFX Smart Lamp", "Automatically adjust lighting with AI.", "69.99", "Lighting", 5, "lifxLampe.jpg"),
            item("Ring Video Doorbell Pro", "Receive notifications when motion is detected at the door.", "249.99", "Security", 16, "ringVideo.jpg"),
            item("SmartThings Hub", "Manage connected devices from a central hub.", "99.99", "Home hubs", 22, "smartThingsHub.jpg"),
            item("Wyze Cam", "Monitor your home with a smart camera and alerts.", "35.99", "Security", 80, "wyzeCam.jpg"),
            item("Roborock S7", "Map rooms and plan cleaning routes with a robot vacuum.", "649.99", "Cleaning", 63, "roborockSaugroboter.jpg"),
            item("Sonos One", "Control music with your voice on a smart speaker.", "199.99", "Speakers", 33, "sonosOneSmartLautsprecher.jpg"),
            item("Nvidia Shield TV", "Stream video with AI image enhancement.", "199.99", "Entertainment", 26, "nvidiaShieldTV.jpg"),
            item("Philips SmartSleep", "Explore sleep patterns with AI analysis.", "399.99", "Wellness", 36, "philipsSmartSleep.jpg"),
            item("Garmin Venu 2", "Track fitness and review activity performance.", "349.99", "Fitness", 69, "garminVenu.jpg"),
            item("Oura Ring", "Track sleep and daily activity.", "299.99", "Fitness", 40, "ouraRing.png")
        ));
    }

    private Product item(String name, String description, String price, String category, int stock, String file) {
        return new Product(name, description, new BigDecimal(price), category, stock, "/images/" + file);
    }
}
