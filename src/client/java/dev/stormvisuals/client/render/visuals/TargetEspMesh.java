package dev.stormvisuals.client.render.visuals;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.stormvisuals.client.render.Color4;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

final class TargetEspMesh {
	private static final Vector3fc LIGHT = new Vector3f(-0.48f, 0.84f, -0.26f).normalize();
	private static final Profile SQUARE = new Profile(4);
	private static final Profile HEXAGON = new Profile(6);
	private static final Profile OCTAGON = new Profile(8);

	private final Matrix4f pose;
	private final VertexConsumer vertices;

	TargetEspMesh(Matrix4f pose, VertexConsumer vertices) {
		this.pose = pose;
		this.vertices = vertices;
	}

	Tube tube(int sides, float aspectRatio) {
		Profile profile = switch (sides) {
			case 4 -> SQUARE;
			case 6 -> HEXAGON;
			case 8 -> OCTAGON;
			default -> throw new IllegalArgumentException("Unsupported tube profile: " + sides);
		};
		return new Tube(profile, aspectRatio);
	}

	void crystal(Vector3fc center, Vector3fc along, Vector3fc outward, float radius, float length, double spin, Color4 color) {
		if (radius < 0.002f || color.a() <= 1f / 255f) {
			return;
		}
		Vector3f axis = along.normalize(new Vector3f());
		Vector3f u = perpendicular(outward, axis, new Vector3f());
		Vector3f v = axis.cross(u, new Vector3f());
		Vector3f top = center.fma(length, axis, new Vector3f());
		Vector3f bottom = center.fma(-length * 0.86f, axis, new Vector3f());
		Vector3f upperCenter = center.fma(length * 0.18f, axis, new Vector3f());
		Vector3f lowerCenter = center.fma(-length * 0.28f, axis, new Vector3f());
		Vector3f[] upper = new Vector3f[6];
		Vector3f[] lower = new Vector3f[6];
		for (int i = 0; i < 6; i++) {
			double angle = spin + i * Math.TAU / 6.0;
			float x = (float) Math.cos(angle);
			float y = (float) Math.sin(angle);
			upper[i] = new Vector3f(upperCenter).fma(radius * x, u).fma(radius * y, v);
			lower[i] = new Vector3f(lowerCenter).fma(radius * 0.76f * x, u).fma(radius * 0.76f * y, v);
		}
		Vector3f edge = new Vector3f();
		Vector3f normal = new Vector3f();
		for (int i = 0; i < 6; i++) {
			int next = (i + 1) % 6;
			facet(upper[i], upper[next], top, top, color, edge, normal);
			facet(lower[i], lower[next], upper[next], upper[i], color, edge, normal);
			facet(lower[next], lower[i], bottom, bottom, color, edge, normal);
		}
	}

	void panel(Vector3fc a, Vector3fc b, Vector3fc c, Vector3fc d, Color4 top, Color4 bottom) {
		int upper = top.toArgb();
		int lower = bottom.toArgb();
		quad(a, b, c, d, upper, upper, lower, lower);
		quad(d, c, b, a, lower, lower, upper, upper);
	}

	private void facet(Vector3fc a, Vector3fc b, Vector3fc c, Vector3fc d, Color4 color, Vector3f edge, Vector3f normal) {
		b.sub(a, edge).cross(c.sub(a, normal), normal).normalize();
		int argb = shade(color, normal.dot(LIGHT));
		quad(a, b, c, d, argb, argb, argb, argb);
	}

	private void quad(Vector3fc a, Vector3fc b, Vector3fc c, Vector3fc d, int ca, int cb, int cc, int cd) {
		vertex(a, ca);
		vertex(b, cb);
		vertex(c, cc);
		vertex(d, cd);
	}

	private void vertex(Vector3fc point, int argb) {
		vertices.addVertex(pose, point.x(), point.y(), point.z()).setColor(argb);
	}

	private static int shade(Color4 color, float light) {
		float lit = Math.clamp(0.5f + 0.5f * light, 0f, 1f);
		float diffuse = 0.42f + 0.56f * lit;
		float specular = lit * lit * lit;
		specular *= specular * 0.54f;
		int r = channel(color.r(), diffuse, specular);
		int g = channel(color.g(), diffuse, specular);
		int b = channel(color.b(), diffuse, specular);
		return (Math.round(color.a() * 255f) << 24) | (r << 16) | (g << 8) | b;
	}

	private static int channel(float color, float diffuse, float specular) {
		float base = color * diffuse;
		return Math.round((base + (1f - base) * specular) * 255f);
	}

	private static Vector3f perpendicular(Vector3fc reference, Vector3fc axis, Vector3f dest) {
		return dest.set(reference).fma(-reference.dot(axis), axis).normalize();
	}

	/** Sweeps a lit cross-section along a path, sharing each ring with the next segment. */
	final class Tube {
		private final Profile profile;
		private final float aspectRatio;
		private final Vector3f tangent = new Vector3f();
		private final Vector3f u = new Vector3f();
		private final Vector3f v = new Vector3f();
		private final Vector3f normal = new Vector3f();
		private Ring previous;
		private Ring current;
		private boolean started;

		private Tube(Profile profile, float aspectRatio) {
			this.profile = profile;
			this.aspectRatio = aspectRatio;
			previous = new Ring(profile.x.length);
			current = new Ring(profile.x.length);
		}

		void begin() {
			started = false;
		}

		void ring(Vector3fc center, Vector3fc along, Vector3fc outward, float radius, Color4 color) {
			along.normalize(tangent);
			perpendicular(outward, tangent, u);
			tangent.cross(u, v);
			int sides = profile.x.length;
			for (int i = 0; i < sides; i++) {
				float x = profile.x[i];
				float y = profile.y[i];
				current.points[i].set(center).fma(radius * x * aspectRatio, u).fma(radius * y, v);
				normal.set(u).mul(x / aspectRatio).fma(y, v).normalize();
				current.colors[i] = shade(color, normal.dot(LIGHT));
			}

			if (started) {
				for (int i = 0; i < sides; i++) {
					int next = (i + 1) % sides;
					quad(previous.points[i], previous.points[next], current.points[next], current.points[i],
						previous.colors[i], previous.colors[next], current.colors[next], current.colors[i]);
				}
			}
			Ring swap = previous;
			previous = current;
			current = swap;
			started = true;
		}

		void beam(Vector3fc start, Vector3fc end, Vector3fc outward, float radius, Color4 color) {
			Vector3f axis = end.sub(start, new Vector3f()).normalize();
			begin();
			ring(start, axis, outward, radius, color);
			cap(start, -axis.dot(LIGHT), color, true);
			ring(end, axis, outward, radius, color);
			cap(end, axis.dot(LIGHT), color, false);
		}

		private void cap(Vector3fc center, float light, Color4 color, boolean reverse) {
			int argb = shade(color, light);
			int sides = profile.x.length;
			for (int i = 0; i < sides; i++) {
				Vector3fc a = previous.points[i];
				Vector3fc b = previous.points[(i + 1) % sides];
				quad(center, reverse ? b : a, reverse ? a : b, center, argb, argb, argb, argb);
			}
		}
	}

	private static final class Ring {
		private final Vector3f[] points;
		private final int[] colors;

		private Ring(int sides) {
			points = new Vector3f[sides];
			colors = new int[sides];
			for (int i = 0; i < sides; i++) {
				points[i] = new Vector3f();
			}
		}
	}

	private static final class Profile {
		private final float[] x;
		private final float[] y;

		private Profile(int sides) {
			x = new float[sides];
			y = new float[sides];
			for (int i = 0; i < sides; i++) {
				double angle = (i + 0.5) * Math.TAU / sides;
				x[i] = (float) Math.cos(angle);
				y[i] = (float) Math.sin(angle);
			}
		}
	}
}
