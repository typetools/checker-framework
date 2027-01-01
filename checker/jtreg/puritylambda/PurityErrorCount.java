import java.util.function.Function;
import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;

/**
 * Tests the number of purity errors at a single line, and the declaration that each one names. The
 * flow tests' expected diagnostics cannot tell one error from two errors with the same key on the
 * same line.
 */
public class PurityErrorCount {

  interface SefFunc {
    @SideEffectFree
    String doNothing();
  }

  interface PureFunc {
    @Pure
    String doNothing();
  }

  interface DetFunc {
    @Deterministic
    String doNothing();
  }

  /** Inherits {@code SefFunc.doNothing} and {@code PureFunc.doNothing}, which differ in purity. */
  interface SefAndPureFunc extends SefFunc, PureFunc {}

  /** Inherits {@code SefFunc.doNothing} and {@code DetFunc.doNothing}, which differ in purity. */
  interface SefAndDetFunc extends SefFunc, DetFunc {}

  static String myMethod() {
    return "";
  }

  void methodReferences() {
    // One error, for PureFunc.doNothing, which requires everything that SefFunc.doNothing does.
    SefAndPureFunc f1 = PurityErrorCount::myMethod;
    // Two errors, one for each declaration.
    SefAndDetFunc f2 = PurityErrorCount::myMethod;
  }

  /** Inherits {@code PureFunction.apply}, whose declaring type has type arguments. */
  interface StringLength extends PureFunction<String, Integer> {}

  static Integer unannotatedLength(String s) {
    return s.length();
  }

  void methodReferenceToGenericSupertypeMethod() {
    // One error, for PureFunction.apply.  It names `PureFunction<String, Integer>`, the type that
    // declares the method, with the type arguments that `StringLength` supplies.
    StringLength f3 = PurityErrorCount::unannotatedLength;
  }

  interface PureFunction<T, R> extends Function<T, R> {
    @Override
    @SideEffectFree
    R apply(T t);
  }

  @SideEffectFree
  static int callee(Function<String, Integer> f, String s) {
    return 0;
  }

  int count = 0;

  void lambdaArgument(String s) {
    // The checker checks the body both as an argument to `callee` and against
    // `PureFunction.apply`, but it reports the body's field assignment (`purity.assign.field`)
    // once, naming both methods.  The checker also reports that the argument is less pure than
    // `callee` requires (`purity.functional.argument`).
    callee((PureFunction<String, Integer>) t -> count++, s);
  }

  @Pure
  static int pureCallee(Function<String, Integer> f, String s) {
    return 0;
  }

  void lambdaArgumentToPureCallee(String s) {
    // `pureCallee` requires determinism and side-effect-freedom, and `PureFunction.apply` requires
    // side-effect-freedom.  The checker reports the body's field assignment once, with a message
    // that names both purity kinds and both methods.
    pureCallee((PureFunction<String, Integer>) t -> count++, s);
  }

  @Deterministic
  static int deterministicLength(String t) {
    return t.length();
  }

  void sideEffectingCallInArgumentToPureCallee(String s) {
    // The call is deterministic but not side-effect-free.  Both `PureFunction.apply` and
    // `pureCallee` require side-effect-freedom, so the checker reports the call (`purity.call`)
    // once, naming both methods.
    pureCallee((PureFunction<String, Integer>) t -> deterministicLength(t), s);
  }

  interface DetFunction<T, R> extends Function<T, R> {
    @Override
    @Deterministic
    R apply(T t);
  }

  int impure(String s) {
    return count++;
  }

  void lambdaWithItsOwnRequirement(String s) {
    // `DetFunction.apply` requires determinism and `callee` requires side-effect-freedom.  The
    // checker reports the body's call once, with a message that names both purity kinds and both
    // methods.
    callee((DetFunction<String, Integer>) t -> impure(t), s);
  }

  void localClassInLambda() {
    // The checker checks the initializer of `i` both as part of the lambda and as part of the
    // constructor, but it reports the initializer's field assignment once.
    PureFunction<String, Integer> f =
        t -> {
          class Local {
            int i = count++;

            @SideEffectFree
            Local() {}
          }
          return 0;
        };
  }

  void sameNamedLocalTypes() {
    class Callback {
      @SideEffectFree
      int apply(Function<Function<?, ?>, Integer> f) {
        return 0;
      }
    }
    Callback callee = new Callback();
    class Nested {
      void test() {
        interface Callback extends Function<Function<?, ?>, Integer> {
          @Override
          @SideEffectFree
          Integer apply(Function<?, ?> x);
        }
        // Both methods are named `Callback.apply` and have the same erased parameter types, so the
        // message uses the binary names of their declaring types.
        callee.apply((Callback) x -> count++);
      }
    }
  }

  interface Overloaded extends Function<String, Integer> {
    @Override
    @SideEffectFree
    Integer apply(String s);

    @SideEffectFree
    static int apply(Function<String, Integer> f) {
      return 0;
    }
  }

  void overloads() {
    // Both methods are named `Overloaded.apply`, so the message shows their parameter types.
    Overloaded.apply((Overloaded) s -> count++);
  }

  static class Nested1 {
    interface Callback extends Function<String, Integer> {
      @Override
      @SideEffectFree
      Integer apply(String s);
    }
  }

  static class Nested2 {
    static class Callback {
      @SideEffectFree
      static int apply(Function<String, Integer> f) {
        return 0;
      }
    }
  }

  void sameNamedMemberTypes() {
    // Both methods are named `Callback.apply`, so the message uses the binary names of their
    // declaring types.
    Nested2.Callback.apply((Nested1.Callback) s -> count++);
  }

  void localParameterType() {
    class Arg {}
    interface Callback extends Function<Arg, Integer> {
      @Override
      @SideEffectFree
      Integer apply(Arg arg);

      @SideEffectFree
      static int apply(Function<Arg, Integer> f) {
        return 0;
      }
    }
    // The message uses the binary name of the local class `Arg`, which has no canonical name.
    Callback.apply((Callback) arg -> count++);
  }

  interface SefGetter {
    @SideEffectFree
    int get();
  }

  interface SefSubGetter extends SefGetter {
    @Override
    @SideEffectFree
    int get();
  }

  class ImpureBase {
    public int get() {
      return count++;
    }
  }

  // One error, for SefSubGetter.get.  A call through SefGetter.get also can run ImpureBase.get, but
  // SefGetter.get requires nothing that SefSubGetter.get does not.
  class SubGetterImpl extends ImpureBase implements SefSubGetter {}

  interface PureGetter {
    @Pure
    int get();
  }

  /** Inherits {@code SefGetter.get} and {@code PureGetter.get}, which differ in purity. */
  interface SefAndPureGetter extends SefGetter, PureGetter {}

  // One error, for PureGetter.get.  A call through SefGetter.get also can run ImpureBase.get, but
  // SefGetter.get requires nothing that PureGetter.get does not.
  class SefAndPureGetterImpl extends ImpureBase implements SefAndPureGetter {}
}
