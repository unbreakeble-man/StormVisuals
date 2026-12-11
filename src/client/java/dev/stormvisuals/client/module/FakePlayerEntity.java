package dev.stormvisuals.client.module;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Stationary client-side player entity named "FakePlayer" that supports all visual modules
 * (TargetESP, TargetHUD, HitColor, CustomHitbox, Crosshair) and authentic local hit/crit
 * simulation in both singleplayer survival and multiplayer servers without sending entity
 * attack/interact packets to the server.
 */
public final class FakePlayerEntity extends RemotePlayer {
	public static final String FAKE_NAME = "FakePlayer";
	public static final int FAKE_ENTITY_ID = -1_337_001;
	private static final UUID FAKE_UUID = UUID.nameUUIDFromBytes(
		"StormVisuals:FakePlayer".getBytes(StandardCharsets.UTF_8)
	);
	private static final EquipmentSlot[] COPIED_SLOTS = {
		EquipmentSlot.HEAD,
		EquipmentSlot.CHEST,
		EquipmentSlot.LEGS,
		EquipmentSlot.FEET,
		EquipmentSlot.MAINHAND,
		EquipmentSlot.OFFHAND
	};

	private double anchorX;
	private double anchorY;
	private double anchorZ;
	private float anchorYRot;
	private float anchorXRot;
	private float anchorHeadRot;

	private PlayerSkin skin;
	private int lastHurtTick = 0;
	private boolean autoHeal = true;

	public FakePlayerEntity(ClientLevel level, LocalPlayer source, boolean copySkin, boolean copyGear, boolean autoHeal) {
		super(level, new GameProfile(FAKE_UUID, FAKE_NAME));
		this.setId(FAKE_ENTITY_ID);
		this.noPhysics = true;
		this.autoHeal = autoHeal;
		this.entityData.set(DATA_PLAYER_MODE_CUSTOMISATION, (byte) 0x7F);
		this.setHealth(this.getMaxHealth());
		this.setAbsorptionAmount(0.0F);
		this.setCustomNameVisible(true);
		applySkinFrom(source, copySkin);
		applyGearFrom(source, copyGear);
		anchorAt(source);
	}

	public void anchorAt(LocalPlayer source) {
		this.anchorX = source.getX();
		this.anchorY = source.getY();
		this.anchorZ = source.getZ();
		this.anchorYRot = source.getYRot();
		this.anchorXRot = source.getXRot();
		this.anchorHeadRot = source.getYHeadRot();

		this.snapTo(this.anchorX, this.anchorY, this.anchorZ, this.anchorYRot, this.anchorXRot);
		this.setYHeadRot(this.anchorHeadRot);
		this.setYBodyRot(this.anchorYRot);
		this.setOldPosAndRot();
		this.yHeadRotO = this.anchorHeadRot;
		this.yBodyRotO = this.anchorYRot;
		this.setDeltaMovement(Vec3.ZERO);
		this.setOnGround(true);
		this.hurtMarked = false;
	}

	public void applySkinFrom(LocalPlayer source, boolean copySkin) {
		if (copySkin && source != null) {
			PlayerSkin localSkin = source.getSkin();
			this.skin = localSkin != null ? localSkin : DefaultPlayerSkin.get(FAKE_UUID);
		} else {
			this.skin = DefaultPlayerSkin.get(FAKE_UUID);
		}
	}

	public void applyGearFrom(LocalPlayer source, boolean copyGear) {
		for (EquipmentSlot slot : COPIED_SLOTS) {
			ItemStack stack = (copyGear && source != null) ? source.getItemBySlot(slot).copy() : ItemStack.EMPTY;
			this.setItemSlot(slot, stack);
		}
	}

	public void setAutoHeal(boolean autoHeal) {
		this.autoHeal = autoHeal;
	}

	@Override
	public GameType gameMode() {
		return GameType.SURVIVAL;
	}

	@Override
	@Nullable
	protected PlayerInfo getPlayerInfo() {
		return null;
	}

	@Override
	public PlayerSkin getSkin() {
		return this.skin != null ? this.skin : DefaultPlayerSkin.get(FAKE_UUID);
	}

	@Override
	public Component getName() {
		return Component.literal(FAKE_NAME);
	}

	@Override
	public Component getDisplayName() {
		return Component.literal(FAKE_NAME);
	}

	@Override
	public boolean shouldShowName() {
		return true;
	}

	@Override
	public boolean isPickable() {
		return !this.isRemoved();
	}

	@Override
	public boolean isAttackable() {
		return !this.isRemoved();
	}

	@Override
	public boolean isPushable() {
		return false;
	}

	@Override
	public boolean isPushedByFluid() {
		return false;
	}

	@Override
	protected void pushEntities() {
	}

	@Override
	protected void doPush(Entity entity) {
	}

	@Override
	public void push(Entity entity) {
	}

	@Override
	public void push(Vec3 vec) {
	}

	@Override
	public void push(double x, double y, double z) {
	}

	@Override
	public void lerpMotion(Vec3 motion) {
	}

	@Override
	public void knockback(double strength, double x, double z, DamageSource source, float damage, boolean playSound) {
	}

	@Override
	public void knockback(double strength, double x, double z, DamageSource source, float damage) {
	}

	@Override
	public void dealDefaultKnockback(DamageSource source, float damage, boolean playSound) {
	}

	@Override
	public void travel(Vec3 movementInput) {
	}

	@Override
	public void move(MoverType type, Vec3 movement) {
	}

	@Override
	public void onEquipItem(EquipmentSlot slot, ItemStack oldItem, ItemStack newItem) {
	}

	@Override
	protected boolean doesEmitEquipEvent(EquipmentSlot slot) {
		return false;
	}

	@Override
	public void tick() {
		super.tick();

		// Keep FakePlayer strictly anchored in place with zero velocity/knockback drift
		this.setDeltaMovement(Vec3.ZERO);
		this.hurtMarked = false;
		if (this.getX() != this.anchorX || this.getY() != this.anchorY || this.getZ() != this.anchorZ) {
			this.setPos(this.anchorX, this.anchorY, this.anchorZ);
		}
		this.xo = this.anchorX;
		this.yo = this.anchorY;
		this.zo = this.anchorZ;
		this.setYRot(this.anchorYRot);
		this.setXRot(this.anchorXRot);
		this.yRotO = this.anchorYRot;
		this.xRotO = this.anchorXRot;
		this.yHeadRot = this.anchorHeadRot;
		this.yHeadRotO = this.anchorHeadRot;
		this.yBodyRot = this.anchorYRot;
		this.yBodyRotO = this.anchorYRot;
		this.setOnGround(true);
		this.deathTime = 0;

		if (this.getHealth() <= 0.0F) {
			this.setHealth(this.getMaxHealth());
		}

		// Gentle out-of-combat HP recovery so TargetHUD stays fresh between tests
		if (this.autoHeal
			&& this.getHealth() < this.getMaxHealth()
			&& (this.tickCount - this.lastHurtTick) >= 80
			&& (this.tickCount % 4) == 0) {
			this.setHealth(Math.min(this.getMaxHealth(), this.getHealth() + 0.5F));
		}
	}

	/**
	 * Handles a local left-click attack from the client player in both singleplayer survival
	 * and multiplayer servers without sending any invalid entity packet over the network.
	 */
	public void onClientAttacked(Player attacker, ClientLevel clientLevel) {
		if (attacker == null || clientLevel == null || this.isRemoved()) {
			return;
		}

		float strength = attacker.getAttackStrengthScale(0.5F);
		boolean fullStrength = strength > 0.9F;
		ItemStack weapon = attacker.getMainHandItem();
		DamageSource damageSource = clientLevel.damageSources().playerAttack(attacker);

		float baseDamage = (float) attacker.getAttributeValue(Attributes.ATTACK_DAMAGE);
		float enchantBonus = computeWeaponEnchantBonus(weapon) * strength;
		float scaledBase = baseDamage * (0.2F + strength * strength * 0.8F);
		scaledBase += weapon.getItem().getAttackDamageBonus(this, scaledBase, damageSource);

		// Reset local attack cooldown bar & custom dynamic crosshair spread
		attacker.resetAttackStrengthTicker();

		boolean falling = !attacker.onGround()
			&& !attacker.getAbilities().flying
			&& (attacker.fallDistance > 0.0 || attacker.getDeltaMovement().y < -0.05);
		boolean isCrit = fullStrength
			&& falling
			&& !attacker.onClimbable()
			&& !attacker.isInWater()
			&& !attacker.isMobilityRestricted()
			&& !attacker.isPassenger();

		if (isCrit) {
			scaledBase *= 1.5F;
		}

		float rawDamage = Math.max(0.5F, scaledBase + enchantBonus);
		float mitigatedDamage = applyArmorMitigation(rawDamage, damageSource);

		boolean freshHit;
		float appliedDamage;
		if (this.invulnerableTime > 10) {
			if (mitigatedDamage <= this.lastHurt) {
				clientLevel.playLocalSound(
					attacker.getX(), attacker.getY(), attacker.getZ(),
					SoundEvents.PLAYER_ATTACK_NODAMAGE, SoundSource.PLAYERS, 1.0F, 1.0F, false
				);
				return;
			}
			appliedDamage = mitigatedDamage - this.lastHurt;
			this.lastHurt = mitigatedDamage;
			freshHit = false;
		} else {
			appliedDamage = mitigatedDamage;
			this.lastHurt = mitigatedDamage;
			this.invulnerableTime = 20;
			freshHit = true;
		}

		// Update HP (cycles cleanly back to max HP on lethal hit so FakePlayer stays alive for visuals)
		float nextHp = this.getHealth() - appliedDamage;
		if (nextHp <= 0.0F) {
			this.setHealth(this.getMaxHealth());
		} else {
			this.setHealth(nextHp);
		}
		this.lastHurtTick = this.tickCount;

		if (freshHit) {
			// Triggers hurtTime = 10 -> HitColor flash + vanilla hurt tint!
			this.animateHurt(0.0F);
			float hurtPitch = 0.8F + this.random.nextFloat() * 0.4F;
			clientLevel.playLocalSound(
				this.getX(), this.getY(), this.getZ(),
				SoundEvents.PLAYER_HURT, SoundSource.PLAYERS, 1.0F, hurtPitch, false
			);
		}

		// Ensure zero knockback / drift
		this.setDeltaMovement(Vec3.ZERO);
		this.hurtMarked = false;
		attacker.setLastHurtMob(this);

		// Crit / sweep / strong / weak / enchanted particles & local sounds
		if (isCrit) {
			attacker.crit(this);
			clientLevel.playLocalSound(
				attacker.getX(), attacker.getY(), attacker.getZ(),
				SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1.0F, 1.0F, false
			);
		} else if (fullStrength && attacker.isSprinting()) {
			clientLevel.playLocalSound(
				attacker.getX(), attacker.getY(), attacker.getZ(),
				SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 1.0F, 1.0F, false
			);
		} else if (fullStrength && isSwordSweep(attacker, weapon)) {
			spawnSweepParticle(attacker, clientLevel);
			clientLevel.playLocalSound(
				attacker.getX(), attacker.getY(), attacker.getZ(),
				SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0F, 1.0F, false
			);
		} else if (fullStrength) {
			clientLevel.playLocalSound(
				attacker.getX(), attacker.getY(), attacker.getZ(),
				SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1.0F, 1.0F, false
			);
		} else {
			clientLevel.playLocalSound(
				attacker.getX(), attacker.getY(), attacker.getZ(),
				SoundEvents.PLAYER_ATTACK_WEAK, SoundSource.PLAYERS, 1.0F, 1.0F, false
			);
		}

		if (enchantBonus > 0.0F) {
			attacker.magicCrit(this);
		}
	}

	private static boolean isSwordSweep(Player attacker, ItemStack weapon) {
		if (!attacker.onGround() || attacker.isSprinting() || !weapon.is(ItemTags.SWORDS)) {
			return false;
		}
		double horizontalSpeedSqr = attacker.getKnownMovement().horizontalDistanceSqr();
		double maxSpeed = attacker.getSpeed() * 2.5;
		return horizontalSpeedSqr < maxSpeed * maxSpeed;
	}

	private static void spawnSweepParticle(Player attacker, ClientLevel level) {
		double dx = -Mth.sin(attacker.getYRot() * Mth.DEG_TO_RAD);
		double dz = Mth.cos(attacker.getYRot() * Mth.DEG_TO_RAD);
		level.addParticle(
			ParticleTypes.SWEEP_ATTACK,
			attacker.getX() + dx,
			attacker.getY(0.5),
			attacker.getZ() + dz,
			0.0, 0.0, 0.0
		);
	}

	private static float computeWeaponEnchantBonus(ItemStack weapon) {
		if (weapon == null || weapon.isEmpty()) {
			return 0.0F;
		}
		ItemEnchantments enchantments = weapon.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
		if (enchantments.isEmpty()) {
			return 0.0F;
		}
		for (var entry : enchantments.entrySet()) {
			Holder<Enchantment> holder = entry.getKey();
			int level = entry.getIntValue();
			if (level > 0 && holder.is(Enchantments.SHARPNESS)) {
				return 0.5F * level + 0.5F;
			}
		}
		return 0.0F;
	}

	private float applyArmorMitigation(float damage, DamageSource source) {
		double armor = 0.0;
		double toughness = 0.0;
		int protectionTotal = 0;

		for (EquipmentSlot slot : new EquipmentSlot[] {
			EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
		}) {
			ItemStack stack = this.getItemBySlot(slot);
			if (stack.isEmpty()) {
				continue;
			}
			ItemAttributeModifiers modifiers = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
			armor += modifiers.compute(Attributes.ARMOR, 0.0, slot);
			toughness += modifiers.compute(Attributes.ARMOR_TOUGHNESS, 0.0, slot);

			ItemEnchantments enchants = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
			for (var entry : enchants.entrySet()) {
				if (entry.getKey().is(Enchantments.PROTECTION)) {
					protectionTotal += entry.getIntValue();
				}
			}
		}

		float afterArmor = armor > 0.0
			? CombatRules.getDamageAfterAbsorb(this, damage, source, (float) armor, (float) toughness)
			: damage;
		return protectionTotal > 0
			? CombatRules.getDamageAfterMagicAbsorb(afterArmor, protectionTotal)
			: afterArmor;
	}
}
