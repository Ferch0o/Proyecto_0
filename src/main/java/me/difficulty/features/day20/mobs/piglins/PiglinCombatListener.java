
package me.difficulty.features.day20.mobs.piglins;

import me.difficulty.core.day.DayManager;
import me.difficulty.core.mobs.CustomMobRegistry;
import me.difficulty.core.mobs.MobIds;

import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.PiglinAbstract;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.WitherSkeleton;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;

import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

public final class PiglinCombatListener
        implements Listener {

    private final DayManager dayManager;
    private final CustomMobRegistry registry;

    public PiglinCombatListener(
            DayManager dayManager,
            CustomMobRegistry registry
    ) {
        this.dayManager = dayManager;
        this.registry = registry;
    }

    /*
     * ========================================
     * DIA 20 - NEUTRALIDAD ENTRE FACCIONES
     * ========================================
     *
     * Los siguientes mobs personalizados
     * NO deben atacarse entre si:
     *
     * WITHER SKELETONS:
     * - Wither Corrupto
     * - Guardian de la Fortaleza
     *
     * PIGLINS:
     * - Piglin Corrupto
     * - Piglin Explosivo
     * - Rey Piglin
     *
     * Esto NO modifica:
     * - Agresividad contra jugadores
     * - Combate entre mobs vanilla
     * - Combates contra otros mobs
     * - Drops personalizados
     * - Danos ambientales
     */

    /*
     * ========================================
     * IMPEDIR SELECCION DE OBJETIVO
     * ========================================
     *
     * Evita que los miembros de estas
     * dos facciones se seleccionen
     * como enemigos.
     *
     * Se aplica en ambos sentidos.
     */
    @EventHandler(
            priority = EventPriority.HIGHEST,
            ignoreCancelled = true
    )
    public void onMutualTarget(
            EntityTargetLivingEntityEvent event
    ) {

        if (!dayManager.isAtLeast(20)) {
            return;
        }

        LivingEntity target = event.getTarget();

        if (target == null) {
            return;
        }

        if (!(event.getEntity()
                instanceof LivingEntity attacker)) {
            return;
        }

        if (areOpposingCustomFactions(
                attacker,
                target
        )) {
            event.setCancelled(true);
        }
    }

    /*
     * ========================================
     * IMPEDIR DANO ENTRE FACCIONES
     * ========================================
     *
     * Segunda proteccion:
     *
     * - Ataques cuerpo a cuerpo
     * - Flechas
     * - Otros proyectiles con tirador
     *   identificado
     *
     * Evita muertes accidentales entre
     * las dos facciones personalizadas.
     *
     * No protege frente a lava, caidas,
     * Hoglins u otros enemigos.
     */
    @EventHandler(
            priority = EventPriority.HIGHEST,
            ignoreCancelled = true
    )
    public void onMutualDamage(
            EntityDamageByEntityEvent event
    ) {

        if (!dayManager.isAtLeast(20)) {
            return;
        }

        if (!(event.getEntity()
                instanceof LivingEntity victim)) {
            return;
        }

        LivingEntity attacker =
                resolveAttacker(event.getDamager());

        if (attacker == null) {
            return;
        }

        if (areOpposingCustomFactions(
                attacker,
                victim
        )) {
            event.setCancelled(true);
        }
    }

    /*
     * ========================================
     * IDENTIFICAR ATACANTE REAL
     * ========================================
     *
     * Si el dano es directo, usamos
     * la propia entidad.
     *
     * Si proviene de un proyectil,
     * comprobamos quien lo disparo.
     */
    private LivingEntity resolveAttacker(
            Entity damager
    ) {

        if (damager instanceof LivingEntity living) {
            return living;
        }

        if (damager instanceof Projectile projectile
                && projectile.getShooter()
                instanceof LivingEntity shooter) {

            return shooter;
        }

        return null;
    }

    /*
     * ========================================
     * COMPROBAR FACCIONES OPUESTAS
     * ========================================
     *
     * Solo se bloquea:
     *
     * Piglin personalizado
     *          VS
     * Wither Skeleton personalizado
     *
     * En ambos sentidos.
     */
    private boolean areOpposingCustomFactions(
            LivingEntity first,
            LivingEntity second
    ) {

        return (
                isCustomPiglin(first)
                        && isCustomWitherSkeleton(second)
        ) || (
                isCustomWitherSkeleton(first)
                        && isCustomPiglin(second)
        );
    }

    /*
     * ========================================
     * IDENTIFICAR PIGLINS PERSONALIZADOS
     * ========================================
     *
     * PiglinAbstract incluye:
     * - Piglin
     * - PiglinBrute
     */
    private boolean isCustomPiglin(
            LivingEntity entity
    ) {

        if (!(entity instanceof PiglinAbstract)) {
            return false;
        }

        return registry.is(
                entity,
                MobIds.CORRUPTED_PIGLIN
        ) || registry.is(
                entity,
                MobIds.EXPLOSIVE_PIGLIN
        ) || registry.is(
                entity,
                MobIds.KING_PIGLIN
        );
    }

    /*
     * ========================================
     * IDENTIFICAR WITHER SKELETONS CUSTOM
     * ========================================
     */
    private boolean isCustomWitherSkeleton(
            LivingEntity entity
    ) {

        if (!(entity instanceof WitherSkeleton)) {
            return false;
        }

        return registry.is(
                entity,
                MobIds.CORRUPTED_WITHER_SKELETON
        ) || registry.is(
                entity,
                MobIds.FORTRESS_GUARDIAN
        );
    }

    /*
     * ========================================
     * PIGLIN CORRUPTO
     * ELIMINAR VELOCIDAD AL GOLPEAR
     * ========================================
     *
     * Mecánica original conservada.
     */
    @EventHandler(
            priority = EventPriority.HIGHEST,
            ignoreCancelled = true
    )
    public void onCorruptedHit(
            EntityDamageByEntityEvent event
    ) {

        if (!dayManager.isAtLeast(20)) {
            return;
        }

        if (!(event.getDamager()
                instanceof Piglin piglin)) {
            return;
        }

        if (!registry.is(
                piglin,
                MobIds.CORRUPTED_PIGLIN
        )) {
            return;
        }

        if (!(event.getEntity()
                instanceof Player player)) {
            return;
        }

        if (event.getDamage() <= 0.0) {
            return;
        }

        /*
         * El escudo frontal protege
         * contra esta habilidad.
         */
        if (isShieldFacingAttacker(
                player,
                piglin
        )) {
            return;
        }

        player.removePotionEffect(
                PotionEffectType.SPEED
        );
    }

    /*
     * ========================================
     * PIGLIN EXPLOSIVO
     * INMUNIDAD A EXPLOSIONES
     * ========================================
     *
     * Mecánica original conservada.
     */
    @EventHandler(
            priority = EventPriority.HIGHEST,
            ignoreCancelled = true
    )
    public void onExplosionDamage(
            EntityDamageEvent event
    ) {

        if (!dayManager.isAtLeast(20)) {
            return;
        }

        if (!(event.getEntity()
                instanceof Piglin piglin)) {
            return;
        }

        if (!registry.is(
                piglin,
                MobIds.EXPLOSIVE_PIGLIN
        )) {
            return;
        }

        EntityDamageEvent.DamageCause cause =
                event.getCause();

        if (cause ==
                EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                || cause ==
                EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {

            event.setCancelled(true);
        }
    }

    /*
     * ========================================
     * COMPROBAR ESCUDO FRONTAL
     * ========================================
     *
     * Mecánica original conservada.
     */
    private boolean isShieldFacingAttacker(
            Player player,
            Piglin attacker
    ) {

        if (!player.isBlocking()) {
            return false;
        }

        Vector towardAttacker = attacker
                .getEyeLocation()
                .toVector()
                .subtract(
                        player.getEyeLocation().toVector()
                );

        Vector facing = player
                .getEyeLocation()
                .getDirection();

        towardAttacker.setY(0.0);
        facing.setY(0.0);

        if (towardAttacker.lengthSquared() < 0.0001
                || facing.lengthSquared() < 0.0001) {
            return false;
        }

        return facing.normalize()
                .dot(towardAttacker.normalize()) > 0.0;
    }
}