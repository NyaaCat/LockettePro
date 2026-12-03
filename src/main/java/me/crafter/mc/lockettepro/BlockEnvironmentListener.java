package me.crafter.mc.lockettepro;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.BlockFace;
import org.bukkit.Material;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Player;
import org.bukkit.entity.Silverfish;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Wither;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.util.Map;
import java.util.UUID;

public class BlockEnvironmentListener implements Listener {
    private static final Map<String, AuthorizedDispense> authorizedDispenses = new ConcurrentHashMap<>();

    private record AuthorizedDispense(UUID playerId) {}

    private static final Cache<String, Boolean> redstoneDispenseLockCache = CacheBuilder.newBuilder()
            .maximumSize(4096)
            .expireAfterWrite(100, TimeUnit.MILLISECONDS)
            .build();

    // Prevent explosion break block
    @EventHandler(priority = EventPriority.HIGH)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (Config.isProtectionExempted("explosion")) return;
        event.blockList().removeIf(LocketteProAPI::isProtected);
    }

    // Prevent bed break block
    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (Config.isProtectionExempted("explosion")) return;
        event.blockList().removeIf(LocketteProAPI::isProtected);
    }

    // Prevent tree break block
    @EventHandler(priority = EventPriority.HIGH)
    public void onStructureGrow(StructureGrowEvent event) {
        if (Config.isProtectionExempted("growth")) return;
        for (BlockState blockstate : event.getBlocks()) {
            if (LocketteProAPI.isProtected(blockstate.getBlock())) {
                event.setCancelled(true);
                return;
            }
        }
    }

    // Prevent piston extend break lock
    @EventHandler(priority = EventPriority.HIGH)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (Config.isProtectionExempted("piston")) return;
        for (Block block : event.getBlocks()) {
            if (LocketteProAPI.isProtected(block)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    // Prevent piston retract break lock
    @EventHandler(priority = EventPriority.HIGH)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (Config.isProtectionExempted("piston")) return;
        for (Block block : event.getBlocks()) {
            if (LocketteProAPI.isProtected(block)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    // Prevent redstone current open doors
    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockRedstoneChange(BlockRedstoneEvent event) {
        if (Config.isProtectionExempted("redstone")) return;
        if (isDispenserOrDropper(event.getBlock()) && hasValidAuthorizationPass(event.getBlock())) return;
        if (LocketteProAPI.isProtected(event.getBlock())) {
            event.setNewCurrent(event.getOldCurrent());
        }
    }

    // Prevent redstone-triggered dispensing from protected dispenser/dropper
    // A nearby button or lever interaction carries the player identity. Grant a short,
    // block-specific pass only when that player has write/use access to the locked container.
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerUseRedstoneControl(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        if (Config.isProtectionExempted("redstone")) return;

        Block control = event.getClickedBlock();
        Material type = control.getType();
        String name = type.name();
        if (!(type == Material.LEVER || name.endsWith("_BUTTON"))) return;

        Player player = event.getPlayer();
        // Search the configured Manhattan radius around the control. This supports
        // compact redstone layouts without tracing arbitrary circuits across the world.
        int radius = Config.getRedstoneControlSearchDistance();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                int remaining = radius - Math.abs(dx) - Math.abs(dy);
                if (remaining < 0) continue;
                for (int dz = -remaining; dz <= remaining; dz++) {
                    authorizeNearbyContainer(control.getRelative(dx, dy, dz), player);
                }
            }
        }
    }

    private static void authorizeNearbyContainer(Block candidate, Player player) {
        if (!isDispenserOrDropper(candidate) || !LocketteProAPI.isContainerRedstoneEffectivelyLocked(candidate)) return;
        if (LocketteProAPI.isUser(candidate, player)) {
            String key = blockKey(candidate);
            AuthorizedDispense pass = new AuthorizedDispense(player.getUniqueId());
            authorizedDispenses.put(key, pass);
            CompatibleScheduler.runTaskLater(LockettePro.getPlugin(), candidate.getLocation(),
                    () -> authorizedDispenses.remove(key, pass), Config.getRedstoneControlPassTicks());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockDispense(BlockDispenseEvent event) {
        if (Config.isProtectionExempted("redstone")) return;
        AuthorizedDispense pass = authorizedDispenses.remove(blockKey(event.getBlock()));
        if (pass != null && pass.expiresAtMillis() >= System.currentTimeMillis()) return;
        if (isRedstoneDispenseLocked(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    private static boolean isDispenserOrDropper(Block block) {
        return block.getType() == Material.DISPENSER || block.getType() == Material.DROPPER;
    }

    private static String blockKey(Block block) {
        return block.getWorld().getUID() + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ();
    }

    private static boolean hasValidAuthorizationPass(Block block) {
        return authorizedDispenses.containsKey(blockKey(block));
    }

    private boolean isRedstoneDispenseLocked(Block block) {
        if (block == null) return false;

        // PDC path already uses ContainerPdcLockManager runtime KV cache.
        if (ContainerPdcLockManager.isContainerBlock(block)) {
            ContainerPdcLockManager.LockData data = ContainerPdcLockManager.getLockData(block);
            if (data.hasPdcData()) {
                return LocketteProAPI.isContainerRedstoneEffectivelyLocked(block);
            }
        }

        // Sign-only fallback path: keep a tiny local cache for high-frequency redstone ticks.
        String key = block.getWorld().getUID() + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ();
        Boolean cached = redstoneDispenseLockCache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        boolean locked = LocketteProAPI.isContainerRedstoneEffectivelyLocked(block);
        redstoneDispenseLockCache.put(key, locked);
        return locked;
    }

    // Prevent villager open door
    @EventHandler(priority = EventPriority.HIGH)
    public void onVillagerOpenDoor(EntityInteractEvent event) {
        if (Config.isProtectionExempted("villager")) return;
        // Explicitly to villager vs all doors
        if (event.getEntity() instanceof Villager &&
                (LocketteProAPI.isSingleDoorBlock(event.getBlock()) || LocketteProAPI.isDoubleDoorBlock(event.getBlock())) &&
                LocketteProAPI.isProtected(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    // Prevent mob change block
    @EventHandler(priority = EventPriority.HIGH)
    public void onMobChangeBlock(EntityChangeBlockEvent event) {
        if ((event.getEntity() instanceof Enderman && !Config.isProtectionExempted("enderman")) ||// enderman pick up/place block
                (event.getEntity() instanceof Wither && !Config.isProtectionExempted("wither")) ||// wither break block
                (event.getEntity() instanceof Zombie && !Config.isProtectionExempted("zombie")) ||// zombie break door
                (event.getEntity() instanceof Silverfish && !Config.isProtectionExempted("silverfish"))) {
            if (LocketteProAPI.isProtected(event.getBlock())) {
                event.setCancelled(true);
            }
        }// ignore other reason (boat break lily pad, arrow ignite tnt, etc)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoadSyncPdc(ChunkLoadEvent event) {
        Utils.queueRefreshLockedContainerPdcTagsInChunk(event.getChunk());
    }

}

