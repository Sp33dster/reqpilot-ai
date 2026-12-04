package com.reqpilot.reqpilot_ai;

import org.springframework.boot.SpringApplication;

public class TestReqpilotAiApplication {

	public static void main(String[] args) {
		SpringApplication.from(ReqpilotAiApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
