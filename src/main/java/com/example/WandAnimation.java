package com.example;

import java.util.ArrayList;
import java.util.List;

import com.mojang.math.Transformation;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import org.joml.Quaternionf;
import org.joml.Vector3f;

// Timeline from the Blockbench animation (in ticks, 20 per second):
//  0 .. 29  : the whole wand rises out of the ground (1.46 s)
// 29 .. 48  : the four hands open outward by 90 degrees (0.96 s)
// 48 .. 248 : the wand stays open for 10 seconds, then disappears
public final class WandAnimation {

	private static final int RISE_TICKS = 29;
	private static final int OPEN_END_TICK = 48;
	private static final int LIFETIME_TICKS = 248;
	private static final double RISE = 6.688;        // how far the wand climbs (blocks)
	private static final double CYL_HEIGHT = 6.625;  // cylinder height (blocks)
	private static final double CYL_CENTER_Y = -3.5625;
	private static final double CUBE_CENTER_Y = -0.875;
	private static final double HAND_LENGTH = 4.375;
	private static final double HAND_THICK = 0.25;
	private static final double HAND_H = 0.5;
	private static final double HAND_REACH = 0.9;    // how far the hands sit from the wand

	private static class Anim {
		final ServerLevel level;
		final Vec3 origin;
		final Display.ItemDisplay cyl;
		final Display.ItemDisplay cube;
		final List<Display.ItemDisplay> hands = new ArrayList<>();
		int age = 0;

		Anim(ServerLevel level, Vec3 origin) {
			this.level = level;
			this.origin = origin;
			this.cyl = makePart(level, ExampleMod.WAND_CYL);
			this.cube = makePart(level, ExampleMod.WAND_CUBE);
			for (int i = 0; i < 4; i++) {
				hands.add(makePart(level, ExampleMod.WAND_HAND));
			}
		}
	}

	private static final List<Anim> ACTIVE = new ArrayList<>();

	private WandAnimation() {}

	public static void start(ServerLevel level, Vec3 origin) {
		Anim a = new Anim(level, origin);
		level.addFreshEntity(a.cyl);
		level.addFreshEntity(a.cube);
		for (Display.ItemDisplay h : a.hands) level.addFreshEntity(h);
		ACTIVE.add(a);
		level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 2.0f, 0.8f);
	}

	private static Display.ItemDisplay makePart(ServerLevel level, Item item) {
		Display.ItemDisplay d = new Display.ItemDisplay(displayType("item_display"), level);
		d.setItemStack(new ItemStack(item));
		d.setBillboardConstraints(Display.BillboardConstraints.FIXED);
		return d;
	}

	@SuppressWarnings("unchecked")
	private static <T extends Display> EntityType<T> displayType(String name) {
		return (EntityType<T>) BuiltInRegistries.ENTITY_TYPE.getValue(
				Identifier.fromNamespaceAndPath("minecraft", name));
	}

	public static void tick(MinecraftServer server) {
		for (int i = ACTIVE.size() - 1; i >= 0; i--) {
			Anim a = ACTIVE.get(i);
			a.age++;

			if (a.age > LIFETIME_TICKS) {
				a.cyl.discard();
				a.cube.discard();
				for (Display.ItemDisplay h : a.hands) h.discard();
				ACTIVE.remove(i);
				continue;
			}
			update(a);
		}
	}

	private static void update(Anim a) {
		double rise = RISE * ease(Math.min(a.age, RISE_TICKS) / (double) RISE_TICKS);
		double open = ease(clamp((a.age - RISE_TICKS) / (double) (OPEN_END_TICK - RISE_TICKS)));
		Vec3 o = a.origin;

		// Cylinder and cube go up together with the wand
		place(a.cyl, o.x, o.y + CYL_CENTER_Y + rise, o.z, 1.0, CYL_HEIGHT, 1.0, new Quaternionf());
		place(a.cube, o.x, o.y + CUBE_CENTER_Y + rise, o.z, 1.0, HAND_H, 1.0, new Quaternionf());

		// Top of the wand, where the hands are attached
		double topY = o.y + (CYL_CENTER_Y + CYL_HEIGHT / 2.0) + rise;

		// Each hand starts lying flat, then tilts up by 90 degrees
		for (int i = 0; i < 4; i++) {
			double ang = i * Math.PI / 2.0;
			double dx = Math.cos(ang);
			double dz = Math.sin(ang);

			// Horizontal rest position (flat), then moves to the standing position
			double flatX = o.x + dx * HAND_REACH;
			double flatZ = o.z + dz * HAND_REACH;
			double standX = o.x + dx * HAND_THICK;
			double standZ = o.z + dz * HAND_THICK;
			double hx = lerp(flatX, standX, open);
			double hz = lerp(flatZ, standZ, open);
			double hy = topY + lerp(0.0, HAND_LENGTH / 2.0, open);

			// Lay the rod along the arm direction, then tilt it by 'open * 90 degrees'
			Quaternionf dirRot = new Quaternionf().rotationY((float) -ang);
			Quaternionf tilt = new Quaternionf().rotationAxis(
					(float) (open * Math.PI / 2.0), (float) (-Math.sin(ang)), 0f, (float) Math.cos(ang));
			Quaternionf rot = new Quaternionf(tilt).mul(dirRot);

			place(a.hands.get(i), hx, hy, hz, HAND_LENGTH, HAND_H, HAND_THICK, rot);
		}
	}

	// Sets a display so that a unit cube becomes a box of (sx, sy, sz) blocks centered at (x, y, z)
	private static void place(Display.ItemDisplay d, double x, double y, double z,
							  double sx, double sy, double sz, Quaternionf rot) {
		d.setPos(x, y, z);
		d.setTransformation(new Transformation(
				new Vector3f(0, 0, 0),
				rot,
				new Vector3f((float) sx, (float) sy, (float) sz),
				new Quaternionf()));
	}

	private static double ease(double t) {
		t = clamp(t);
		return t * t * (3 - 2 * t);
	}

	private static double clamp(double t) {
		return Math.max(0.0, Math.min(1.0, t));
	}

	private static double lerp(double a, double b, double t) {
		return a + (b - a) * t;
	}
}
