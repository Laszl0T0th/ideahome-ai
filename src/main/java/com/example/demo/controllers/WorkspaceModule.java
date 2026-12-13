package com.example.demo.controllers;

import java.util.List;

public record WorkspaceModule(String name, String description, String icon, String path) {
    public static final List<WorkspaceModule> ALL = List.of(
        new WorkspaceModule("Employee Directory", "View employee profiles and update contact details.", "people", "/employee"),
        new WorkspaceModule("AI Products", "Explore smart devices, ask the product assistant and discover Qwen.", "chip", "/ai-products"),
        new WorkspaceModule("Smart Home", "Manage connected devices and home automations.", "home", null)
    );

    public boolean isAvailable() {
        return path != null;
    }
}
