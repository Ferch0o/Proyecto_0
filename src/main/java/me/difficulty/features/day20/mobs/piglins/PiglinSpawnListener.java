
package me.difficulty.features.day20.mobs.piglins;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;

import me.difficulty.core.day.DayManager;
import me.difficulty.core.mobs.CustomMobRegistry;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;

import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.PiglinBrute;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;

import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

public final class PiglinSpawnListener implements Listener {

    /*
     * ========================================
     * CONFIGURACION - DIA 20
     * ========================================
     */

    private static final int CORRUPTED_CHANCE = 50;
    private static final int EXPLOSIVE_CHANCE = 40;

    // El 10% restante corresponde al Rey Piglin.
    private static final int CHUNKS_PER_TICK = 3;

    private final JavaPlugin plugin;
    private final DayManager dayManager;
    private final CustomMobRegistry registry;

    private final CorruptedPiglin corrupted;
    private final ExplosivePiglin explosive;
    private final KingPiglin king;

    private final NamespacedKey vanillaExemptKey;

    /*
     * Evita programar varias conversiones
     * del mismo Piglin simultaneamente.
     */
    private final Set<UUID> pendingConversions =
            new HashSet<>();

    /*
     * Evita generar varios Reyes
     * a partir de un mismo Piglin.
     */
    private final Set<UUID> pendingKings =
            new HashSet<>();

    /*
     * Cola de chunks para procesarlos
     * gradualmente.
     */
    private final Queue<Chunk> pendingChunks =
            new ArrayDeque<>();

    private final Set<String> queuedChunks =
            new HashSet<>();

    /*
     * ========================================
     * CONSTRUCTOR
     * ========================================
     *
     * Conserva los parametros originales
     * utilizados por Day20Bootstrap.
     */

    public PiglinSpawnListener(
            DayManager dayManager,
            CustomMobRegistry registry,
            CorruptedPiglin corrupted,
            ExplosivePiglin explosive,
            KingPiglin king
    ) {

        this.plugin = JavaPlugin.getProvidingPlugin(
                PiglinSpawnListener.class
        );

        this.dayManager = dayManager;
        this.registry = registry;

        this.corrupted = corrupted;
        this.explosive = explosive;
        this.king = king;

        this.vanillaExemptKey = new NamespacedKey(
                plugin,
                "piglin_vanilla_exempt"
        );

        dayManager.addDayChangeListener(
                this::onDayChange
        );

        /*
         * Procesar un maximo de
         * tres chunks por tick.
         */
        Bukkit.getScheduler().runTaskTimer(
                plugin,
                this::processPendingChunks,
                1L,
                1L
        );

        /*
         * Revisar chunks que ya esten
         * cargados si el servidor inicia
         * en el dia 20 o posterior.
         */
        Bukkit.getScheduler().runTask(
                plugin,
                () -> {
                    if (dayManager.isAtLeast(20)) {
                        enqueueLoadedChunks();
                    }
                }
        );
    }

    /*
     * ========================================
     * APARICIONES MANUALES
     * ========================================
     *
     * Los Piglins generados mediante
     * comandos, huevos o por plugins
     * permanecen vanilla.
     *
     * NATURAL y SPAWNER continuan
     * siendo elegibles.
     */

    @EventHandler(
            priority = EventPriority.HIGHEST,
            ignoreCancelled = true
    )
    public void onSpawn(CreatureSpawnEvent event) {

        if (!dayManager.isAtLeast(20)) {
            return;
        }

        Entity entity = event.getEntity();

        if (!isNether(entity.getWorld())) {
            return;
        }

        if (!(entity instanceof Piglin)
                && !(entity instanceof PiglinBrute)) {
            return;
        }

        LivingEntity living = (LivingEntity) entity;

        /*
         * No marcar mobs personalizados.
         */
        if (registry.getMobId(living).isPresent()) {
            return;
        }

        CreatureSpawnEvent.SpawnReason reason =
                event.getSpawnReason();

        boolean manual = switch (reason) {

            case COMMAND,
                 CUSTOM,
                 EGG,
                 SPAWNER_EGG,
                 DISPENSE_EGG -> true;

            default -> false;
        };

        if (manual) {

            living.getPersistentDataContainer().set(
                    vanillaExemptKey,
                    PersistentDataType.BYTE,
                    (byte) 1
            );
        }
    }

    /*
     * ========================================
     * ENTIDAD INCORPORADA AL MUNDO
     * ========================================
     *
     * CORRECCION PRINCIPAL:
     *
     * Nunca ejecutar convertIfNeeded()
     * directamente dentro de este evento.
     *
     * Paper podria estar procesando
     * la incorporacion de la entidad.
     *
     * Programamos la conversion
     * para un tick posterior.
     */

    @EventHandler(
            priority = EventPriority.MONITOR
    )
    public void onEntityAdded(
            EntityAddToWorldEvent event
    ) {

        if (!dayManager.isAtLeast(20)) {
            return;
        }

        scheduleConversion(event.getEntity());
    }

    /*
     * ========================================
     * ENTIDADES CARGADAS DESDE DISCO
     * ========================================
     */

    @EventHandler
    public void onEntitiesLoad(
            EntitiesLoadEvent event
    ) {

        if (!dayManager.isAtLeast(20)) {
            return;
        }

        Chunk chunk = event.getChunk();

        if (!isNether(chunk.getWorld())) {
            return;
        }

        scheduleChunk(chunk);
    }

    /*
     * ========================================
     * CARGA DE CHUNKS
     * ========================================
     *
     * Permite detectar tambien Piglins
     * existentes en los Bastiones.
     */

    @EventHandler
    public void onChunkLoad(
            ChunkLoadEvent event
    ) {

        if (!dayManager.isAtLeast(20)) {
            return;
        }

        if (!isNether(event.getWorld())) {
            return;
        }

        scheduleChunk(event.getChunk());
    }

    /*
     * ========================================
     * CAMBIO AL DIA 20
     * ========================================
     */

    private void onDayChange(
            int previous,
            int current
    ) {

        if (previous < 20 && current >= 20) {

            enqueueLoadedChunks();

            plugin.getLogger().info(
                    "Dia 20: revisando Piglins " +
                            "de los chunks cargados."
            );
        }
    }

    /*
     * ========================================
     * PROGRAMAR REVISION DE CHUNKS
     * ========================================
     */

    private void scheduleChunk(Chunk chunk) {

        Bukkit.getScheduler().runTaskLater(
                plugin,
                () -> {

                    if (chunk.isLoaded()) {
                        enqueueChunk(chunk);
                    }
                },
                2L
        );
    }

    private void enqueueLoadedChunks() {

        for (World world : Bukkit.getWorlds()) {

            if (!isNether(world)) {
                continue;
            }

            for (Chunk chunk : world.getLoadedChunks()) {
                enqueueChunk(chunk);
            }
        }
    }

    private void enqueueChunk(Chunk chunk) {

        if (!isNether(chunk.getWorld())) {
            return;
        }

        String key = getChunkKey(chunk);

        if (queuedChunks.add(key)) {
            pendingChunks.add(chunk);
        }
    }

    private String getChunkKey(Chunk chunk) {

        return chunk.getWorld().getUID()
                + ":" + chunk.getX()
                + ":" + chunk.getZ();
    }

    /*
     * ========================================
     * PROCESAR CHUNKS
     * ========================================
     *
     * No forzar la carga de chunks
     * ni generar entidades adicionales.
     */

    private void processPendingChunks() {

        if (!dayManager.isAtLeast(20)) {

            pendingChunks.clear();
            queuedChunks.clear();

            return;
        }

        for (int i = 0;
             i < CHUNKS_PER_TICK
                     && !pendingChunks.isEmpty();
             i++) {

            Chunk chunk = pendingChunks.poll();

            queuedChunks.remove(
                    getChunkKey(chunk)
            );

            if (!chunk.isLoaded()) {
                continue;
            }

            for (Entity entity : chunk.getEntities()) {

                /*
                 * Todas las rutas utilizan
                 * la misma conversion segura.
                 */
                scheduleConversion(entity);
            }
        }
    }

    /*
     * ========================================
     * PROGRAMAR CONVERSION SEGURA
     * ========================================
     *
     * Se usa tanto para entidades nuevas
     * como para entidades de chunks.
     *
     * Evita conversiones simultaneas
     * del mismo UUID.
     */

    private void scheduleConversion(Entity entity) {

        if (!dayManager.isAtLeast(20)) {
            return;
        }

        if (!isNether(entity.getWorld())) {
            return;
        }

        if (!(entity instanceof LivingEntity living)) {
            return;
        }

        if (!(living instanceof Piglin)
                && !(living instanceof PiglinBrute)) {
            return;
        }

        /*
         * No convertir mobs personalizados.
         */
        if (registry.getMobId(living).isPresent()) {
            return;
        }

        /*
         * No convertir Piglins manuales.
         */
        if (living.getPersistentDataContainer().has(
                vanillaExemptKey,
                PersistentDataType.BYTE
        )) {
            return;
        }

        UUID uuid = living.getUniqueId();

        if (pendingKings.contains(uuid)) {
            return;
        }

        /*
         * Si ya hay una tarea pendiente,
         * no crear otra.
         */
        if (!pendingConversions.add(uuid)) {
            return;
        }

        /*
         * CORRECCION:
         * Posponer hasta el siguiente tick.
         */
        Bukkit.getScheduler().runTask(
                plugin,
                () -> {

                    try {

                        if (!dayManager.isAtLeast(20)) {
                            return;
                        }

                        /*
                         * Buscar la entidad actual
                         * y verificar que sigue viva
                         * e incorporada al mundo.
                         */
                        Entity current = Bukkit.getEntity(uuid);

                        if (current == null
                                || !current.isValid()
                                || current.isDead()) {
                            return;
                        }

                        convertIfNeeded(current);

                    } catch (Exception exception) {

                        plugin.getLogger().log(
                                Level.SEVERE,
                                "Error convirtiendo Piglin "
                                        + uuid,
                                exception
                        );

                    } finally {

                        pendingConversions.remove(uuid);
                    }
                }
        );
    }

    /*
     * ========================================
     * CONVERSION DE PIGLINS
     * ========================================
     *
     * Este metodo ya no se ejecuta
     * directamente durante
     * EntityAddToWorldEvent.
     */

    private void convertIfNeeded(Entity entity) {

        if (!dayManager.isAtLeast(20)) {
            return;
        }

        if (!isNether(entity.getWorld())) {
            return;
        }

        if (!(entity instanceof LivingEntity living)) {
            return;
        }

        if (!(living instanceof Piglin)
                && !(living instanceof PiglinBrute)) {
            return;
        }

        if (!living.isValid() || living.isDead()) {
            return;
        }

        /*
         * Nunca configurar dos veces
         * el mismo mob personalizado.
         */
        if (registry.getMobId(living).isPresent()) {
            return;
        }

        /*
         * Respetar apariciones manuales.
         */
        if (living.getPersistentDataContainer().has(
                vanillaExemptKey,
                PersistentDataType.BYTE
        )) {
            return;
        }

        /*
         * ====================================
         * PIGLIN BRUTO: 100% REY
         * ====================================
         */

        if (living instanceof PiglinBrute brute) {

            king.apply(brute);
            return;
        }

        /*
         * ====================================
         * PIGLIN NORMAL
         * ====================================
         */

        Piglin piglin = (Piglin) living;

        UUID uuid = piglin.getUniqueId();

        if (pendingKings.contains(uuid)) {
            return;
        }

        /*
         * Solo cambiar su edad
         * si todavia es bebe.
         *
         * Ahora se realiza despues de
         * incorporar el mob al mundo.
         */
        if (!piglin.isAdult()) {
            piglin.setAdult();
        }

        /*
         * Probabilidades:
         *
         * 0-49  = Corrupto  (50%)
         * 50-89 = Explosivo (40%)
         * 90-99 = Rey      (10%)
         */
        int roll = ThreadLocalRandom
                .current()
                .nextInt(100);

        if (roll < CORRUPTED_CHANCE) {

            corrupted.apply(piglin);
            return;
        }

        if (roll <
                CORRUPTED_CHANCE + EXPLOSIVE_CHANCE) {

            explosive.apply(piglin);
            return;
        }

        /*
         * El Rey necesita convertirse
         * en una entidad PiglinBrute.
         */
        scheduleKingConversion(piglin);
    }

    /*
     * ========================================
     * CONVERTIR PIGLIN EN REY
     * ========================================
     *
     * Mantener la sustitucion segura
     * que ya utilizaba el proyecto.
     */

    private void scheduleKingConversion(
            Piglin piglin
    ) {

        UUID uuid = piglin.getUniqueId();

        if (!pendingKings.add(uuid)) {
            return;
        }

        Bukkit.getScheduler().runTask(
                plugin,
                () -> {

                    try {

                        if (!dayManager.isAtLeast(20)) {
                            return;
                        }

                        if (!piglin.isValid()
                                || piglin.isDead()) {
                            return;
                        }

                        if (!isNether(piglin.getWorld())) {
                            return;
                        }

                        if (registry.getMobId(
                                piglin
                        ).isPresent()) {
                            return;
                        }

                        if (piglin.getPersistentDataContainer()
                                .has(
                                        vanillaExemptKey,
                                        PersistentDataType.BYTE
                                )) {
                            return;
                        }

                        Location location =
                                piglin.getLocation().clone();

                        World world = location.getWorld();

                        if (world == null) {
                            return;
                        }

                        /*
                         * Crear primero el nuevo Rey.
                         *
                         * El consumidor king::apply
                         * configura al PiglinBrute
                         * antes de incorporarlo
                         * al mundo.
                         */
                        PiglinBrute newKing = world.spawn(
                                location,
                                PiglinBrute.class,
                                CreatureSpawnEvent
                                        .SpawnReason.CUSTOM,
                                king::apply
                        );

                        /*
                         * No eliminar el Piglin
                         * original si el Rey
                         * no pudo incorporarse.
                         */
                        if (!newKing.isValid()) {

                            plugin.getLogger().warning(
                                    "No se pudo generar "
                                            + "Rey Piglin en "
                                            + location
                            );

                            return;
                        }

                        /*
                         * Sustitucion completada.
                         */
                        piglin.remove();

                    } catch (Exception exception) {

                        plugin.getLogger().log(
                                Level.SEVERE,
                                "Error convirtiendo "
                                        + "Piglin en Rey.",
                                exception
                        );

                    } finally {

                        pendingKings.remove(uuid);
                    }
                }
        );
    }

    /*
     * ========================================
     * COMPROBAR DIMENSION
     * ========================================
     */

    private boolean isNether(World world) {

        return world != null
                && world.getEnvironment()
                == World.Environment.NETHER;
    }
}