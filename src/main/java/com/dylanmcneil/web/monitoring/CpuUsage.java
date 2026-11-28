package com.dylanmcneil.web.monitoring;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * How much of its CPU allowance the app is using, measured from the CPU time it has used.
 * <p>
 * Micrometer's {@code process.cpu.usage} and {@code system.cpu.usage} come from the JDK's CPU load figures, which
 * read 0 all the time inside Render's container. The CPU time the process has used is counted another way and
 * holds up, so every few seconds this divides the CPU time used since the last look by the wall time that passed.
 * <p>
 * The allowance is the container's CPU limit (cgroup {@code cpu.max}), e.g. 0.1 of a CPU on Render's free plan,
 * or every processor when there is no limit. The JDK rounds a limit up to a whole CPU, which would make an app
 * using all of its 0.1 look 10% busy.
 */
@Component
public final class CpuUsage {

	/** From 0 to 1: the share of {@link #cpus()} used over the last interval. */
	static final String USAGE = "site.process.cpu.usage";
	static final String CPUS = "site.process.cpus";

	private static final Path CGROUP_CPU_MAX = Path.of("/sys/fs/cgroup/cpu.max");
	private static final Pattern WHITESPACE = Pattern.compile("\\s+");

	private final LongSupplier cpuNanos;
	private final LongSupplier wallNanos;
	private final double cpus;
	private long lastCpu = -1;
	private long lastWall;
	private volatile double usage = Double.NaN;

	@Autowired
	public CpuUsage(MeterRegistry meters) {
		this(meters, CpuUsage::processCpuNanos, System::nanoTime,
				allowance(cpuMax(), Runtime.getRuntime().availableProcessors()));
	}

	CpuUsage(MeterRegistry meters, LongSupplier cpuNanos, LongSupplier wallNanos, double cpus) {
		this.cpuNanos = cpuNanos;
		this.wallNanos = wallNanos;
		this.cpus = cpus;
		Gauge.builder(USAGE, this, c -> c.usage)
				.description("Share of the app's CPU allowance used over the last few seconds, from 0 to 1")
				.strongReference(true)
				.register(meters);
		Gauge.builder(CPUS, this, CpuUsage::cpus)
				.description("CPUs the app may use: its container's limit, or every processor without one")
				.strongReference(true)
				.register(meters);
		sample();
	}

	double cpus() {
		return cpus;
	}

	@Scheduled(fixedRateString = "${monitoring.cpu.interval:5s}")
	public synchronized void sample() {
		long cpu = cpuNanos.getAsLong();
		long wall = wallNanos.getAsLong();
		if (cpu < 0) {
			// Not measurable here
			usage = Double.NaN;
			return;
		}
		if (lastCpu >= 0 && wall > lastWall) {
			usage = Math.clamp((cpu - lastCpu) / ((wall - lastWall) * cpus), 0.0, 1.0);
		}
		lastCpu = cpu;
		lastWall = wall;
	}

	/**
	 * The CPUs a cgroup v2 {@code cpu.max} ("quota period", in microseconds, or "max period" for no limit) allows,
	 * or {@code processors} without a limit or when it cannot be read.
	 */
	static double allowance(@Nullable String cpuMax, int processors) {
		if (cpuMax != null) {
			List<String> parts = WHITESPACE.splitAsStream(cpuMax.trim()).toList();
			if (parts.size() == 2 && !parts.getFirst().equals("max")) {
				try {
					double quota = Double.parseDouble(parts.get(0));
					double period = Double.parseDouble(parts.get(1));
					if (quota > 0 && period > 0) {
						return Math.min(quota / period, processors);
					}
				} catch (NumberFormatException e) {
					// Fall through to the processors
				}
			}
		}
		return processors;
	}

	private static @Nullable String cpuMax() {
		try {
			return Files.readString(CGROUP_CPU_MAX);
		} catch (IOException | SecurityException e) {
			return null;
		}
	}

	private static long processCpuNanos() {
		return ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os
				? os.getProcessCpuTime()
				: -1;
	}
}
