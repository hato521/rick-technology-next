package cn.zzydd.mcmod.rick_technology.client.api;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;

/**
 * Optional client-only integration point for add-ons that extend the portal-gun screen.
 * The parent mod never loads an add-on class directly.
 */
@FunctionalInterface
public interface PortalGunScreenExtension {
    PortalGunScreenExtension NONE = screen -> { };

    void initialize(PortalGunScreen screen);
}
