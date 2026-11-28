package com.dylanmcneil.web.monitoring;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Runs AccessRecorder's flush and clean-up on a schedule (the market enables scheduling only when it is on). */
@Configuration
@EnableScheduling
class MonitoringConfig {
}
