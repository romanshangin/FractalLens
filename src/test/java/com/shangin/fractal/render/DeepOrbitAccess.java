package com.shangin.fractal.render;

import com.shangin.fractal.formula.FractalSample;
import com.shangin.fractal.render.MandelbrotPerturbationRenderBackend.PreciseSampler;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

/**
 * Test-only access to the private scalar perturbation path, so that the interleaved screen
 * measures and compares against the production code itself and leaves it unchanged. The handles
 * are constants, which the JIT inlines like direct calls.
 */
final class DeepOrbitAccess {
    private static final Class<?> BACKEND = MandelbrotPerturbationRenderBackend.class;
    private static final Class<?> REFERENCE = nested("ReferenceOrbit");
    private static final Class<?> RESULT = nested("PerturbationResult");

    private static final MethodHandle PERTURB_SCALAR = method(BACKEND, "perturbScalar");
    private static final MethodHandle PERTURB_FROM_RECOVERY = method(BACKEND, "perturbFromRecovery");
    private static final MethodHandle NEAR_RADIUS_DECISION = method(BACKEND, "nearRadiusDecision");
    private static final MethodHandle HIGH_PRECISION = method(BACKEND, "calculateHighPrecision");
    private static final MethodHandle LOSES_RESOLUTION = method(nested("CoordinateDeltas"), "losesPixelResolution");
    private static final MethodHandle RESULT_SAMPLE = method(RESULT, "sample");
    private static final MethodHandle RESULT_ITERATIONS = method(RESULT, "executedIterations");
    private static final MethodHandle RESULT_RELIABLE = method(RESULT, "reliable");
    private static final MethodHandle RESULT_REBASES = method(RESULT, "modifiedRebaseCount");
    private static final MethodHandle REFERENCE_C_REAL = method(REFERENCE, "cReal");
    private static final MethodHandle REFERENCE_C_IMAGINARY = method(REFERENCE, "cImaginary");

    private DeepOrbitAccess() {}

    /** The arrays and exact centre of a private reference orbit, with the orbit itself. */
    record Reference(Object orbit, double[] real, double[] imaginary, double[] glitchThresholds,
                     int lastValidIteration) {
        static Reference of(Object orbit) {
            return new Reference(orbit, (double[]) call(orbit, "real"), (double[]) call(orbit, "imaginary"),
                    (double[]) call(orbit, "glitchThresholds"), (int) call(orbit, "lastValidIteration"));
        }

        static Reference create(RenderJob job) {
            PreciseRenderGrid grid = job.preciseGrid();
            return create(job, grid.realAt((job.width() - 1) / 2), grid.imaginaryAt((job.height() - 1) / 2));
        }

        static Reference create(RenderJob job, BigDecimal real, BigDecimal imaginary) {
            try {
                Method create = Arrays.stream(REFERENCE.getDeclaredMethods())
                        .filter(m -> m.getName().equals("create") && m.getParameterCount() == 5)
                        .findFirst().orElseThrow();
                create.setAccessible(true);
                BooleanSupplier never = () -> false;
                return of(create.invoke(null, job, real, imaginary, job.preciseGrid().mathContext(), never));
            } catch (ReflectiveOperationException exception) {
                throw new AssertionError(exception);
            }
        }

        /**
         * The same orbit with every glitch threshold multiplied and its end moved, for tests. With
         * the production threshold a glitched orbit always rebases first.
         */
        Reference altered(double thresholdFactor, int lastIteration) {
            try {
                var constructor = REFERENCE.getDeclaredConstructors()[0];
                constructor.setAccessible(true);
                Object[] values = Arrays.stream(REFERENCE.getRecordComponents())
                        .map(component -> call(orbit, component.getName())).toArray();
                values[4] = Arrays.stream(glitchThresholds).map(t -> t * thresholdFactor).toArray();
                values[6] = lastIteration;
                return of(constructor.newInstance(values));
            } catch (ReflectiveOperationException exception) {
                throw new AssertionError(exception);
            }
        }

        BigDecimal cReal() {
            try {
                return (BigDecimal) REFERENCE_C_REAL.invokeExact(orbit);
            } catch (Throwable failure) { throw rethrow(failure); }
        }

        BigDecimal cImaginary() {
            try {
                return (BigDecimal) REFERENCE_C_IMAGINARY.invokeExact(orbit);
            } catch (Throwable failure) { throw rethrow(failure); }
        }
    }

    /** Private state of a production sampler. */
    record SamplerState(RenderJob job, MathContext mathContext, Reference primary, boolean hasBlaTable,
                        RecoveryReferenceLattice<?> recovery, BigDecimal realStep, BigDecimal imaginaryStep) {
        static SamplerState of(PreciseSampler sampler) {
            return new SamplerState((RenderJob) field(sampler, "job"), (MathContext) field(sampler, "mathContext"),
                    Reference.of(field(sampler, "primary")), field(sampler, "primaryBla") != null,
                    (RecoveryReferenceLattice<?>) field(sampler, "recovery"),
                    (BigDecimal) field(sampler, "realStep"), (BigDecimal) field(sampler, "imaginaryStep"));
        }
    }

    static Object perturbScalar(Reference reference, double deltaReal, double deltaImaginary, boolean onReference,
                                boolean requireErrorBound, int maxIterations, BooleanSupplier cancelled) {
        try {
            return (Object) PERTURB_SCALAR.invokeExact(reference.orbit(), deltaReal, deltaImaginary, onReference,
                    requireErrorBound, maxIterations, (Object) cancelled);
        } catch (Throwable failure) { throw rethrow(failure); }
    }

    static Object perturbFromRecovery(Object orbit, BigDecimal real, BigDecimal imaginary, SamplerState state,
                                      BooleanSupplier cancelled) {
        try {
            return (Object) PERTURB_FROM_RECOVERY.invokeExact(orbit, (Object) real, (Object) imaginary,
                    (Object) state.realStep(), (Object) state.imaginaryStep(), (Object) state.mathContext(),
                    state.job().maxIterations(), (Object) cancelled);
        } catch (Throwable failure) { throw rethrow(failure); }
    }

    static int nearRadiusDecision(Object orbit, int referenceIteration, double deltaReal, double deltaImaginary,
                                  double deltaError, boolean onReference) {
        try {
            return (int) NEAR_RADIUS_DECISION.invokeExact(orbit, referenceIteration, deltaReal, deltaImaginary,
                    deltaError, onReference);
        } catch (Throwable failure) { throw rethrow(failure); }
    }

    static FractalSample highPrecision(BigDecimal real, BigDecimal imaginary, SamplerState state,
                                       BooleanSupplier cancelled) {
        try {
            return (FractalSample) (Object) HIGH_PRECISION.invokeExact((Object) real, (Object) imaginary,
                    (Object) state.mathContext(), state.job().maxIterations(), (Object) cancelled);
        } catch (Throwable failure) { throw rethrow(failure); }
    }

    static boolean losesPixelResolution(BigDecimal exact, double approximate, BigDecimal step) {
        try {
            return (boolean) LOSES_RESOLUTION.invokeExact((Object) exact, approximate, (Object) step);
        } catch (Throwable failure) { throw rethrow(failure); }
    }

    static FractalSample sample(Object result) {
        try {
            return (FractalSample) (Object) RESULT_SAMPLE.invokeExact(result);
        } catch (Throwable failure) { throw rethrow(failure); }
    }

    static boolean reliable(Object result) {
        try {
            return (boolean) RESULT_RELIABLE.invokeExact(result);
        } catch (Throwable failure) { throw rethrow(failure); }
    }

    static int iterations(Object result) {
        try {
            return (int) RESULT_ITERATIONS.invokeExact(result);
        } catch (Throwable failure) { throw rethrow(failure); }
    }

    static int rebases(Object result) {
        try {
            return (int) RESULT_REBASES.invokeExact(result);
        } catch (Throwable failure) { throw rethrow(failure); }
    }

    private static Class<?> nested(String name) {
        return Arrays.stream(BACKEND.getDeclaredClasses())
                .filter(type -> type.getSimpleName().equals(name)).findFirst().orElseThrow();
    }

    /** Erases reference types, which are private, and keeps primitives unboxed. BigDecimal getters stay typed. */
    private static MethodHandle method(Class<?> owner, String name) {
        try {
            Method method = Arrays.stream(owner.getDeclaredMethods())
                    .filter(candidate -> candidate.getName().equals(name)).findFirst().orElseThrow();
            method.setAccessible(true);
            MethodHandle handle = MethodHandles.lookup().unreflect(method);
            var type = handle.type().erase();
            return handle.asType(method.getReturnType() == BigDecimal.class
                    ? type.changeReturnType(BigDecimal.class) : type);
        } catch (IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
    }

    private static Object call(Object target, String name) {
        try {
            Method method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            return method.invoke(target);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static Object field(Object target, String name) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static RuntimeException rethrow(Throwable failure) {
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
        throw new AssertionError(failure);
    }
}
