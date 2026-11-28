package com.dylanmcneil.web.monitoring;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class CpuUsageTests {

	private final MeterRegistry meters = new SimpleMeterRegistry();
	private final AtomicLong cpu = new AtomicLong();
	private final AtomicLong wall = new AtomicLong();

	private CpuUsage cpuUsage(double cpus) {
		return new CpuUsage(meters, cpu::get, wall::get, cpus);
	}

	private double usage() {
		return meters.get(CpuUsage.USAGE).gauge().value();
	}

	private void advance(long wallMs, long cpuMs) {
		wall.addAndGet(TimeUnit.MILLISECONDS.toNanos(wallMs));
		cpu.addAndGet(TimeUnit.MILLISECONDS.toNanos(cpuMs));
	}

	@Test
	void measuresTheShareOfTheAllowanceUsedSinceTheLastLook() {
		CpuUsage usage = cpuUsage(0.1);
		// Nothing to compare with yet
		assertThat(usage()).isNaN();

		// 250 ms of CPU in 5 s is half of a 0.1 CPU allowance
		advance(5000, 250);
		usage.sample();
		assertThat(usage()).isCloseTo(0.5, within(1e-9));
		assertThat(meters.get(CpuUsage.CPUS).gauge().value()).isEqualTo(0.1);

		advance(5000, 0);
		usage.sample();
		assertThat(usage()).isZero();

		// Bursts past the limit (it is enforced per period) read as fully used
		advance(5000, 900);
		usage.sample();
		assertThat(usage()).isEqualTo(1.0);
	}

	@Test
	void hasNoValueWhereCpuTimeCannotBeRead() {
		CpuUsage usage = new CpuUsage(meters, () -> -1, wall::get, 1);
		advance(5000, 0);
		usage.sample();
		assertThat(usage()).isNaN();
	}

	@Test
	void readsTheAllowanceFromTheContainerLimit() {
		assertThat(CpuUsage.allowance("10000 100000\n", 1)).isEqualTo(0.1);
		assertThat(CpuUsage.allowance("200000 100000", 4)).isEqualTo(2.0);
		// Never more than the processors there are
		assertThat(CpuUsage.allowance("800000 100000", 4)).isEqualTo(4.0);
		assertThat(CpuUsage.allowance("max 100000", 8)).isEqualTo(8.0);
		assertThat(CpuUsage.allowance(null, 8)).isEqualTo(8.0);
		assertThat(CpuUsage.allowance("nonsense", 2)).isEqualTo(2.0);
	}

	@Test
	void theMetricsReportIt() {
		CpuUsage usage = cpuUsage(0.1);
		advance(5000, 100);
		usage.sample();

		var jvm = MetricsController.jvm(meters);

		assertThat(jvm.processCpu()).isCloseTo(0.2, within(1e-9));
		assertThat(jvm.cpus()).isEqualTo(0.1);
	}
}
