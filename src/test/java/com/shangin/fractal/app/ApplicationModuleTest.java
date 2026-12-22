package com.shangin.fractal.app;

import javafx.application.Application;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ApplicationModuleTest {
    /** Entry points of the javafx:run benchmark profiles; only those profiles compile them. */
    private static final List<String> GRAPHICAL_BENCHMARK_DRIVERS = List.of(
            "com.shangin.fractal.ui.PaletteRecolorBenchmark",
            "com.shangin.fractal.ui.InteractionLatencyBenchmark",
            "com.shangin.fractal.ui.JuliaExplorerLatencyBenchmark",
            "com.shangin.fractal.ui.ComparisonBudgetBenchmark",
            "com.shangin.fractal.ui.GpuRenderBenchmark",
            "com.shangin.fractal.ui.GpuResidentRenderBenchmark",
            "com.shangin.fractal.ui.GpuJuliaBenchmark");

    @Test
    void entryPointDoesNotTriggerTheJavafxSubclassLauncher() throws Exception {
        for (Class<?> entryPoint : new Class<?>[]{FractalLauncher.class, FractalApplication.class,
                ColdStartupBenchmark.class}) {
            assertPlainMainEntryPoint(entryPoint);
        }
    }

    @Test
    void graphicalBenchmarkDriversAreCompiledOnlyByOptInBuilds() throws Exception {
        String compiled = System.getProperty("fractal.graphicalBenchmarkDrivers.compiled");
        assertTrue("true".equals(compiled) || "false".equals(compiled),
                "The build must declare whether it compiles the graphical benchmark drivers");
        Module application = FractalApplication.class.getModule();
        for (String driver : GRAPHICAL_BENCHMARK_DRIVERS) {
            String resource = driver.replace('.', '/') + ".class";
            if (Boolean.parseBoolean(compiled)) {
                assertPlainMainEntryPoint(Class.forName(driver));
            } else {
                assertNull(application.getResourceAsStream(resource),
                        () -> driver + " must not be compiled into the default application module");
                assertThrows(ClassNotFoundException.class, () -> Class.forName(driver));
            }
        }
    }

    private static void assertPlainMainEntryPoint(Class<?> entryPoint) throws NoSuchMethodException {
        assertFalse(Application.class.isAssignableFrom(entryPoint),
                () -> entryPoint.getName() + " must run before the JavaFX toolkit starts");
        var main = entryPoint.getMethod("main", String[].class);
        assertTrue(java.lang.reflect.Modifier.isStatic(main.getModifiers()));
        assertEquals(void.class, main.getReturnType());
    }

    @Test
    void javafxCanLaunchApplicationWithoutExportingInternalApis() {
        Module application = FractalApplication.class.getModule();
        Module graphics = Application.class.getModule();
        assertTrue(application.isNamed(), "This contract requires the modular test runtime");
        assertTrue(application.isOpen("com.shangin.fractal.app", graphics),
                "JavaFX must be able to construct the application reflectively");
        assertTrue(application.isOpen("com.shangin.fractal.ui", graphics),
                "JavaFX must be able to construct benchmark lifecycle adapters reflectively");
        var exports = application.getDescriptor().exports();
        assertTrue(exports.stream().noneMatch(export ->
                export.source().equals("com.shangin.fractal.app")
                        || export.source().equals("com.shangin.fractal.ui")),
                "Application and UI implementation packages must not expose internal model types");
    }
}
