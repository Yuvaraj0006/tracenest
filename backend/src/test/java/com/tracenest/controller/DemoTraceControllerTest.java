package com.tracenest.controller;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DemoTraceController.class)
class DemoTraceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private Tracer tracer;

    @Test
    @DisplayName("GET /v1/demo/trace returns 200 with trace correlation metadata")
    void testDemoTraceEndpoint() throws Exception {
        Span mockSpan = mock(Span.class);
        TraceContext mockContext = mock(TraceContext.class);

        when(tracer.nextSpan()).thenReturn(mockSpan);
        when(mockSpan.name(anyString())).thenReturn(mockSpan);
        when(mockSpan.start()).thenReturn(mockSpan);
        when(mockSpan.context()).thenReturn(mockContext);
        when(tracer.withSpan(mockSpan)).thenReturn(mock(Tracer.SpanInScope.class));

        when(tracer.currentSpan()).thenReturn(mockSpan);
        when(mockContext.traceId()).thenReturn("demo-trace-id-abc");
        when(mockContext.spanId()).thenReturn("demo-span-id-123");

        mockMvc.perform(get("/v1/demo/trace"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.traceId").value("demo-trace-id-abc"))
                .andExpect(jsonPath("$.activeSpanId").value("demo-span-id-123"));

        verify(mockSpan).end();
    }
}
