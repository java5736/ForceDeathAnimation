package forcedeathanimation;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

@Mod(modid = "forcedeathanimation", name = "ForceDeathAnimation", version = "1.0.0",
     acceptedMinecraftVersions = "[1.8.9]", clientSideOnly = true, acceptableRemoteVersions = "*")
public final class ForceDeathAnimation {
    private final List<EntityOtherPlayerMP> bodies = new ArrayList<>();
    private WorldClient world;
    private final Map<EntityOtherPlayerMP, Motion> tracked = new IdentityHashMap<>();

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (world != mc.theWorld || mc.thePlayer == null) {
            world = mc.theWorld;
            bodies.clear();
            tracked.clear();
        }
        if (world == null || mc.thePlayer == null || mc.isGamePaused()) return;

        for (int i = bodies.size() - 1; i >= 0; i--) {
            EntityOtherPlayerMP body = bodies.get(i);
            if (body.deathTime >= 19 || world.getEntityByID(body.getEntityId()) == body) {
                bodies.remove(i);
            } else {
                advance(body);
            }
        }

        for (int i = 0; i < world.playerEntities.size(); i++) {
            EntityPlayer player = world.playerEntities.get(i);
            if (!(player instanceof EntityOtherPlayerMP) || player.isDead || player.deathTime > 0) continue;
            EntityOtherPlayerMP remote = (EntityOtherPlayerMP) player;
            Motion motion = tracked.get(remote);
            if (motion == null) {
                motion = new Motion();
                tracked.put(remote, motion);
                remote.hasPlayerInfo();
            }
            motion.record(remote);
        }

        Iterator<Map.Entry<EntityOtherPlayerMP, Motion>> iterator = tracked.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<EntityOtherPlayerMP, Motion> entry = iterator.next();
            EntityOtherPlayerMP player = entry.getKey();
            Motion motion = entry.getValue();
            if (player.deathTime > 0) {
                iterator.remove();
            } else if ((player.isDead || world.getEntityByID(player.getEntityId()) != player)
                    && !stillLoaded(player)) {
                iterator.remove();
                if (motion.wasRecentlyHurt(player)) {
                    begin(player, motion);
                }
            }
        }
    }

    private boolean stillLoaded(EntityOtherPlayerMP player) {
        for (Entity entity : world.loadedEntityList) {
            if (entity == player) return true;
        }
        return false;
    }

    private static final class Motion {
        private double x, y, z;
        private int remaining;
        private static final int DAMAGE_WINDOW = 30;
        private int lastDamageTick = -DAMAGE_WINDOW;

        private boolean wasRecentlyHurt(EntityOtherPlayerMP player) {
            return player.hurtTime > 0 || player.ticksExisted - lastDamageTick < DAMAGE_WINDOW;
        }

        private void record(EntityOtherPlayerMP player) {
            if (player.hurtTime > 0) {
                lastDamageTick = player.ticksExisted - (player.maxHurtTime - player.hurtTime);
            }
            double dx = player.posX - player.lastTickPosX;
            double dy = player.posY - player.lastTickPosY;
            double dz = player.posZ - player.lastTickPosZ;
            double squared = dx * dx + dy * dy + dz * dz;
            if (squared > 16) {
                remaining = 0;
            } else if (squared >= 0.005 * 0.005) {
                x = dx;
                y = dy;
                z = dz;
                remaining = 3;
            } else if (remaining > 0) {
                remaining--;
            }
        }
    }

    private void begin(EntityOtherPlayerMP p, Motion motion) {
        p.setHealth(0);
        p.clearItemInUse();
        for (int slot = 0; slot <= 4; slot++) p.setCurrentItemOrArmor(slot, null);
        p.motionX = motion.remaining > 0 ? motion.x : 0;
        p.motionY = motion.remaining > 0 ? motion.y : 0;
        p.motionZ = motion.remaining > 0 ? motion.z : 0;
        advance(p);
        bodies.add(p);
    }

    private void advance(EntityOtherPlayerMP p) {
        p.prevPosX = p.lastTickPosX = p.posX;
        p.prevPosY = p.lastTickPosY = p.posY;
        p.prevPosZ = p.lastTickPosZ = p.posZ;
        p.prevRotationPitch = p.rotationPitch;
        p.prevRotationYaw = p.rotationYaw;
        p.prevRotationYawHead = p.rotationYawHead;
        p.prevRenderYawOffset = p.renderYawOffset;
        p.prevSwingProgress = p.swingProgress;
        p.prevLimbSwingAmount = p.limbSwingAmount;
        p.ticksExisted++;
        p.deathTime++;
        if (p.hurtTime > 0) p.hurtTime--;
        p.onLivingUpdate();
        if (p.posX == p.prevPosX && p.posY == p.prevPosY && p.posZ == p.prevPosZ) {
            fall(p);
        } else {
            p.motionX = p.posX - p.prevPosX;
            p.motionY = p.posY - p.prevPosY;
            p.motionZ = p.posZ - p.prevPosZ;
            if (p.motionX * p.motionX + p.motionY * p.motionY + p.motionZ * p.motionZ > 16) {
                p.motionX = p.motionY = p.motionZ = 0;
            }
        }
        double x = p.posX - p.prevPosX;
        double z = p.posZ - p.prevPosZ;
        float stride = Math.min(1, (float) Math.sqrt(x * x + z * z) * 4);
        p.limbSwingAmount += (stride - p.limbSwingAmount) * 0.4F;
        p.limbSwing += p.limbSwingAmount;
    }

    private void fall(EntityOtherPlayerMP p) {
        AxisAlignedBB box = p.getEntityBoundingBox();
        double x = Math.abs(p.motionX) < 0.005 ? 0 : p.motionX;
        double y = Math.abs(p.motionY) < 0.005 ? 0 : p.motionY;
        double z = Math.abs(p.motionZ) < 0.005 ? 0 : p.motionZ;
        float drag = 0.91F;
        if (p.onGround) {
            BlockPos floor = new BlockPos(p.posX, box.minY - 1, p.posZ);
            drag *= world.getBlockState(floor).getBlock().slipperiness;
        }
        List<AxisAlignedBB> blocks = world.getCollisionBoxes(box.addCoord(x, y, z));
        for (AxisAlignedBB block : blocks) y = block.calculateYOffset(box, y);
        box = box.offset(0, y, 0);
        for (AxisAlignedBB block : blocks) x = block.calculateXOffset(box, x);
        box = box.offset(x, 0, 0);
        for (AxisAlignedBB block : blocks) z = block.calculateZOffset(box, z);
        p.onGround = y != p.motionY && p.motionY < -0.005;
        p.setPosition(p.posX + x, p.posY + y, p.posZ + z);
        p.motionX = x == p.motionX ? x * drag : 0;
        p.motionY = ((y == p.motionY ? y : 0) - 0.08) * 0.98F;
        p.motionZ = z == p.motionZ ? z * drag : 0;
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        if (bodies.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld != world) return;
        mc.entityRenderer.enableLightmap();
        RenderHelper.enableStandardItemLighting();
        try {
            for (int i = 0; i < bodies.size(); i++) {
                mc.getRenderManager().renderEntitySimple(bodies.get(i), event.partialTicks);
            }
        } finally {
            RenderHelper.disableStandardItemLighting();
            mc.entityRenderer.disableLightmap();
            GlStateManager.color(1, 1, 1, 1);
        }
    }
}
