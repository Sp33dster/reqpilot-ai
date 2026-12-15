package com.reqpilot.reqpilot_ai.report;

import java.lang.management.ManagementFactory;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * At startup, marks runs that a previous process left {@code PENDING} or {@code RUNNING} (crash,
 * restart during an analysis) as {@code FAILED} ({@code INTERRUPTED}), so no run reports
 * {@code RUNNING} forever. Only runs created before this JVM started are affected: the event fires
 * after the web server accepts requests and after slow startup runners (knowledge ingestion), so
 * runs of the current process may already be running. Assumes a single application instance (see
 * {@link AnalysisService#failInterruptedRuns(Instant)}). A database failure here is logged and
 * does not stop the application.
 */
@Component
class InterruptedRunRecovery {

	private static final Logger log = LoggerFactory.getLogger(InterruptedRunRecovery.class);

	private final AnalysisService analyses;

	InterruptedRunRecovery(AnalysisService analyses) {
		this.analyses = analyses;
	}

	@EventListener(ApplicationReadyEvent.class)
	void failInterruptedRuns() {
		try {
			Instant processStart = Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime());
			int interrupted = analyses.failInterruptedRuns(processStart);
			if (interrupted > 0) {
				log.warn("{} analysis runs were unfinished at startup and are now FAILED (INTERRUPTED)", interrupted);
			}
		}
		catch (DataAccessException ex) {
			log.error("Unfinished analysis runs could not be checked at startup: {}{}", ex.getClass().getName(),
					AnalysisFailure.sqlState(ex));
		}
	}

}
