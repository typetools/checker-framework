// A method reference is checked like an override: a call through the functional method must
// guarantee, of the arguments to the referenced method's functional-interface parameters, the
// purity that the referenced method's body assumes of them.

import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class PurityFunctionalMethodRef {

  @SideEffectFree
  static int applyStatic(Function<String, Integer> f, String s) {
    return f.apply(s);
  }

  @SideEffectFree
  int applyInstance(Function<String, Integer> f, String s) {
    return f.apply(s);
  }

  @FunctionalInterface
  interface Applier {
    @SideEffectFree
    int apply(Function<String, Integer> f, String s);
  }

  @FunctionalInterface
  interface UnboundApplier {
    @SideEffectFree
    int apply(PurityFunctionalMethodRef receiver, Function<String, Integer> f, String s);
  }

  @FunctionalInterface
  interface GenericApplier<T> {
    @SideEffectFree
    int apply(T f, String s);
  }

  @FunctionalInterface
  interface UnannotatedApplier {
    int apply(Function<String, Integer> f, String s);
  }

  void references() {
    Applier a = PurityFunctionalMethodRef::applyStatic;
    Applier b = this::applyInstance;
    UnboundApplier c = PurityFunctionalMethodRef::applyInstance;
    // :: error: [purity.methodref.functional.parameter]
    GenericApplier<Function<String, Integer>> d = PurityFunctionalMethodRef::applyStatic;
    // A call through UnannotatedApplier checks nothing, so it can run applyStatic with a function
    // that has side effects.
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier e = PurityFunctionalMethodRef::applyStatic;
  }

  /** The body relies on the purity of calls to u.apply, but those calls check no argument. */
  @SideEffectFree
  static int runsUnannotated(UnannotatedApplier u) {
    return u.apply(s -> 0, "");
  }

  /** The body relies on the purity of calls to a.apply, and those calls check their argument. */
  @SideEffectFree
  static int runsAnnotated(Applier a) {
    return a.apply(s -> 0, "");
  }

  void passesReferences() {
    // :: error: [purity.methodref.functional.parameter]
    runsUnannotated(PurityFunctionalMethodRef::applyStatic);
    runsAnnotated(PurityFunctionalMethodRef::applyStatic);
  }

  void genericReferences() {
    // Every argument of a call through GenericApplier<PureFunction> is a PureFunction, whose apply
    // method is side-effect-free.
    GenericApplier<PureFunction> f = PurityFunctionalMethodRef::applyStatic;
    // :: error: [purity.methodref.functional.parameter]
    GenericApplier<Function<String, Integer>> g = PurityFunctionalMethodRef::applyStatic;
  }

  /** A subinterface that redeclares {@code Function.apply}, with a stronger guarantee. */
  @FunctionalInterface
  interface PureFunction extends Function<String, Integer> {
    @Override
    @SideEffectFree
    Integer apply(String s);
  }

  @FunctionalInterface
  interface SubApplier {
    @SideEffectFree
    int apply(PureFunction f, String s);
  }

  /** Redeclares {@code UnannotatedApplier.apply}, which a call can still go through. */
  @FunctionalInterface
  interface StrongApplier extends UnannotatedApplier {
    @Override
    @SideEffectFree
    int apply(Function<String, Integer> f, String s);
  }

  void overriddenFunctionalMethod() {
    // A call through UnannotatedApplier.apply can run the reference.
    // :: error: [purity.methodref.functional.parameter]
    StrongApplier a = PurityFunctionalMethodRef::applyStatic;
  }

  /**
   * Inherits two functional methods, {@code Applier.apply} and {@code UnannotatedApplier.apply},
   * neither of which overrides the other.
   */
  @FunctionalInterface
  interface StrongFirstApplier extends Applier, UnannotatedApplier {}

  /** Like {@link StrongFirstApplier}, but with its superinterfaces in the other order. */
  @FunctionalInterface
  interface UnannotatedFirstApplier extends UnannotatedApplier, Applier {}

  void inheritedFunctionalMethods() {
    // A call through UnannotatedApplier.apply can run the reference.
    // :: error: [purity.methodref.functional.parameter]
    StrongFirstApplier a = PurityFunctionalMethodRef::applyStatic;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedFirstApplier b = PurityFunctionalMethodRef::applyStatic;
  }

  @SideEffectFree
  static int ignoreStatic(Function<String, Integer> f, String s) {
    return 0;
  }

  @SideEffectFree
  static int storeStatic(Function<String, Integer> f, String s) {
    Function<String, Integer> g = f;
    return f == null ? 0 : f.hashCode();
  }

  @SideEffectFree
  final int ignoreFinal(Function<String, Integer> f, String s) {
    return 0;
  }

  @SideEffectFree
  int ignoreOverridable(Function<String, Integer> f, String s) {
    return 0;
  }

  @SideEffectFree
  static int passStatic(Function<String, Integer> f, String s) {
    return applyStatic(f, s);
  }

  @SideEffectFree
  static int overwriteStatic(Function<String, Integer> f, String s) {
    f = null;
    return 0;
  }

  @SideEffectFree
  static int overwriteArrayStatic(Function<String, Integer> f, String s) {
    int[] a = new int[1];
    // :: error: [purity.assign.array]
    a[f.apply(s)] = 0;
    return 0;
  }

  void bodyDoesNotRelyOnParameter() {
    // None of these bodies relies on the purity of f, so no call can make one run impure code.
    UnannotatedApplier a = PurityFunctionalMethodRef::ignoreStatic;
    UnannotatedApplier b = PurityFunctionalMethodRef::storeStatic;
    UnannotatedApplier c = this::ignoreFinal;
    UnannotatedApplier f = PurityFunctionalMethodRef::overwriteStatic;
    // The index of the array access calls f.
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier g = PurityFunctionalMethodRef::overwriteArrayStatic;
    // An override of ignoreOverridable might call f.
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier d = this::ignoreOverridable;
    // passStatic relies on the purity of f to call applyStatic.
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier e = PurityFunctionalMethodRef::passStatic;
  }

  /** A subinterface that redeclares {@code Function.apply}, with no purity annotation. */
  @FunctionalInterface
  interface PlainFunction extends Function<String, Integer> {
    @Override
    Integer apply(String s);
  }

  @FunctionalInterface
  interface PlainSubApplier {
    @SideEffectFree
    int apply(PlainFunction f, String s);
  }

  void contravariantCallbackParameter() {
    // A call through SubApplier passes a PureFunction, whose apply is what applyStatic's call to
    // Function.apply runs.
    SubApplier a = PurityFunctionalMethodRef::applyStatic;
    // PlainFunction.apply promises nothing, but a call through PlainSubApplier.apply checks that
    // its argument's implementation of PlainFunction.apply, which is also its implementation of
    // Function.apply, is side-effect-free.
    PlainSubApplier b = PurityFunctionalMethodRef::applyStatic;
  }

  /** A class, not a functional interface, that implements {@code Function.apply} purely. */
  static final class PureImpl implements Function<String, Integer> {
    @Override
    @SideEffectFree
    public Integer apply(String s) {
      return 0;
    }
  }

  /** A class, not a functional interface, that implements {@code Function.apply} impurely. */
  static final class ImpureImpl implements Function<String, Integer> {
    @Override
    public Integer apply(String s) {
      return 0;
    }
  }

  @FunctionalInterface
  interface PureImplApplier {
    int apply(PureImpl f, String s);
  }

  @FunctionalInterface
  interface ImpureImplApplier {
    int apply(ImpureImpl f, String s);
  }

  void classCallbackParameter() {
    // Every argument is a PureImpl, whose apply is side-effect-free.
    PureImplApplier a = PurityFunctionalMethodRef::applyStatic;
    // :: error: [purity.methodref.functional.parameter]
    ImpureImplApplier b = PurityFunctionalMethodRef::applyStatic;
    // A call through GenericApplier<PureImpl>.apply checks nothing about its argument, but every
    // argument is a PureImpl.
    GenericApplier<PureImpl> c = PurityFunctionalMethodRef::applyStatic;
    // :: error: [purity.methodref.functional.parameter]
    GenericApplier<ImpureImpl> d = PurityFunctionalMethodRef::applyStatic;
  }

  @FunctionalInterface
  interface StringGetter {
    String get();
  }

  @FunctionalInterface
  interface ObjectGetter {
    Object get();
  }

  /**
   * Inherits {@code StringGetter.get} and {@code ObjectGetter.get}; neither overrides the other.
   */
  @FunctionalInterface
  interface BothGetter extends StringGetter, ObjectGetter {}

  @SideEffectFree
  static boolean callObjectGetter(ObjectGetter g) {
    return g.get() == null;
  }

  @FunctionalInterface
  interface BothGetterCaller {
    @SideEffectFree
    boolean call(BothGetter g);
  }

  void siblingCallbackMethods() {
    // A call through BothGetterCaller.call checks the argument's implementation of BothGetter's
    // functional method, which is also its implementation of ObjectGetter.get.
    BothGetterCaller a = PurityFunctionalMethodRef::callObjectGetter;
    // A call through GenericCaller<BothGetter>.call checks the argument's implementation of
    // StringGetter.get, which in a BothGetter is also its implementation of ObjectGetter.get.
    GenericCaller<BothGetter> b = PurityFunctionalMethodRef::callObjectGetter;
    // Likewise for an argument whose type is an intersection of the two getters.
    IntersectionCaller c = PurityFunctionalMethodRef::callObjectGetter;
    // A call through OverloadCaller.call checks nothing, because its parameter's type has two
    // different `get` methods and so is not a functional interface.
    // :: error: [purity.methodref.functional.parameter]
    OverloadCaller d = PurityFunctionalMethodRef::callObjectGetter;
  }

  @FunctionalInterface
  interface PureStringGetter {
    @SideEffectFree
    String get();
  }

  /**
   * Inherits {@code PureStringGetter.get} and {@code ObjectGetter.get}; neither overrides the
   * other, but every object of this type implements both with one side-effect-free method.
   */
  @FunctionalInterface
  interface PureBothGetter extends PureStringGetter, ObjectGetter {}

  @FunctionalInterface
  interface UnannotatedCaller<T> {
    boolean call(T g);
  }

  void sharedCallbackImplementation() {
    // A call through UnannotatedCaller<PureBothGetter>.call checks nothing about its argument,
    // but every argument implements ObjectGetter.get with the method that implements the
    // side-effect-free PureStringGetter.get.
    UnannotatedCaller<PureBothGetter> a = PurityFunctionalMethodRef::callObjectGetter;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedCaller<BothGetter> b = PurityFunctionalMethodRef::callObjectGetter;
  }

  @FunctionalInterface
  interface GenericCaller<T extends StringGetter> {
    @SideEffectFree
    boolean call(T g);
  }

  @FunctionalInterface
  interface IntersectionCaller {
    @SideEffectFree
    <T extends ObjectGetter & StringGetter> boolean call(T g);
  }

  /** Declares a {@code get} method that overloads {@code ObjectGetter.get}. */
  @FunctionalInterface
  interface ArgGetter {
    Object get(String s);
  }

  @FunctionalInterface
  interface OverloadCaller {
    @SideEffectFree
    <T extends ObjectGetter & ArgGetter> boolean call(T g);
  }

  @FunctionalInterface
  interface UnannotatedGenericApplier<F> {
    int apply(F f, String s);
  }

  void intersectionCast() {
    Object a = (Applier & java.io.Serializable) PurityFunctionalMethodRef::applyStatic;
    // A call through UnannotatedApplier.apply can run the reference.
    // :: error: [purity.methodref.functional.parameter]
    Object b = (Applier & UnannotatedApplier) PurityFunctionalMethodRef::applyStatic;
    // :: error: [purity.methodref.functional.parameter]
    Object c = (UnannotatedApplier & Applier) PurityFunctionalMethodRef::applyStatic;
    // A call through UnannotatedGenericApplier.apply can run the reference.  The methodref.param
    // error is because the FlowTestChecker's lower bound of the wildcard is @Bottom.
    Object d =
        (UnannotatedGenericApplier<? super Function<String, Integer>> & java.io.Serializable)
            // :: error: [methodref.param] :: error: [purity.methodref.functional.parameter]
            PurityFunctionalMethodRef::applyStatic;
  }

  static <F extends Applier & UnannotatedApplier> void takesApplierFirst(F f) {}

  static <F extends UnannotatedApplier & Applier> void takesUnannotatedFirst(F f) {}

  /** An inferred intersection target is checked like the corresponding intersection cast. */
  void inferredIntersection() {
    // :: error: [purity.methodref.functional.parameter]
    takesApplierFirst(PurityFunctionalMethodRef::applyStatic);
    // :: error: [purity.methodref.functional.parameter]
    takesUnannotatedFirst(PurityFunctionalMethodRef::applyStatic);
  }

  static class SuperBase {
    /** Does not use f, but an override of this method might. */
    @SideEffectFree
    int ignores(Function<String, Integer> f, String s) {
      return 0;
    }

    @SideEffectFree
    int uses(Function<String, Integer> f, String s) {
      return f.apply(s);
    }
  }

  static class SuperSub extends SuperBase {
    void superReferences() {
      // super::ignores runs SuperBase.ignores, not an override of it, and that body does not use f.
      UnannotatedApplier a = super::ignores;
      // :: error: [purity.methodref.functional.parameter]
      UnannotatedApplier b = super::uses;
      // this::ignores might run an override of ignores that uses f.
      // :: error: [purity.methodref.functional.parameter]
      UnannotatedApplier c = this::ignores;
    }
  }

  /** A receiver of this type cannot run an override of SuperBase.ignores. */
  static final class FinalSuperSub extends SuperBase {}

  @FunctionalInterface
  interface UnannotatedUnboundApplier {
    int apply(FinalSuperSub receiver, Function<String, Integer> f, String s);
  }

  void finalReceivers(FinalSuperSub sub) {
    UnannotatedApplier a = sub::ignores;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier b = sub::uses;
    UnannotatedUnboundApplier c = FinalSuperSub::ignores;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedUnboundApplier d = FinalSuperSub::uses;
    // The receiver is the first argument, whose type is the final class FinalSuperSub, though the
    // qualifier names SuperBase.
    UnannotatedUnboundApplier e = SuperBase::ignores;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedUnboundApplier f = SuperBase::uses;
  }

  /** A generic functional method, whose receiver's type is a type variable. */
  @FunctionalInterface
  interface GenericUnboundApplier {
    <R extends FinalSuperSub> int apply(R receiver, Function<String, Integer> f, String s);
  }

  /** A generic functional method, whose receiver's type variable has an overridable upper bound. */
  @FunctionalInterface
  interface GenericSuperBaseApplier {
    <R extends SuperBase> int apply(R receiver, Function<String, Integer> f, String s);
  }

  void typeVariableReceivers() {
    // Every receiver is a FinalSuperSub, the upper bound of R.
    GenericUnboundApplier a = SuperBase::ignores;
    // :: error: [purity.methodref.functional.parameter]
    GenericUnboundApplier b = SuperBase::uses;
    // A receiver might be a subclass of SuperBase that overrides ignores.
    // :: error: [purity.methodref.functional.parameter]
    GenericSuperBaseApplier c = SuperBase::ignores;
  }

  /** A generic method, whose bound receiver's type is a type variable. */
  <R extends FinalSuperSub> void typeVariableBoundReceivers(R sub) {
    UnannotatedApplier a = sub::ignores;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier b = sub::uses;
  }

  /** A final class that overrides SuperBase.ignores with a method that uses f. */
  static final class FinalOverridingSub extends SuperBase {
    @Override
    int ignores(Function<String, Integer> f, String s) {
      return f.apply(s);
    }
  }

  @FunctionalInterface
  interface UnannotatedOverridingApplier {
    int apply(FinalOverridingSub receiver, Function<String, Integer> f, String s);
  }

  void finalOverridingReceivers() {
    // A call runs FinalOverridingSub.ignores, which uses f, not SuperBase.ignores.
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedOverridingApplier a = SuperBase::ignores;
  }

  /**
   * Implements {@code Function.apply} with a side-effect-free default method, and declares an
   * unrelated functional method.
   */
  @FunctionalInterface
  interface PureDefaultFunction extends Function<String, Integer> {
    @Override
    @SideEffectFree
    default Integer apply(String s) {
      return 0;
    }

    int other();
  }

  /** Implements {@code Function.apply} with a default method that has no purity annotation. */
  @FunctionalInterface
  interface ImpureDefaultFunction extends Function<String, Integer> {
    @Override
    default Integer apply(String s) {
      return 0;
    }

    int other();
  }

  @FunctionalInterface
  interface PureDefaultApplier {
    @SideEffectFree
    int apply(PureDefaultFunction f, String s);
  }

  @FunctionalInterface
  interface ImpureDefaultApplier {
    @SideEffectFree
    int apply(ImpureDefaultFunction f, String s);
  }

  void defaultImplementationOfCallback() {
    // applyStatic calls Function.apply, which a PureDefaultFunction implements with a
    // side-effect-free method; a call through PureDefaultApplier checks only `other`.
    PureDefaultApplier a = PurityFunctionalMethodRef::applyStatic;
    // :: error: [purity.methodref.functional.parameter]
    ImpureDefaultApplier b = PurityFunctionalMethodRef::applyStatic;
  }

  /** A class, not a functional interface, whose implementation of apply is side-effect-free. */
  static final class PureFixedFunction implements Function<String, Integer> {
    @Override
    @SideEffectFree
    public Integer apply(String s) {
      return 0;
    }
  }

  /** A class whose implementation of apply has no purity annotation. */
  static final class ImpureFixedFunction implements Function<String, Integer> {
    @Override
    public Integer apply(String s) {
      return 0;
    }
  }

  @FunctionalInterface
  interface PureFixedApplier {
    int apply(PureFixedFunction f, String s);
  }

  @FunctionalInterface
  interface ImpureFixedApplier {
    int apply(ImpureFixedFunction f, String s);
  }

  void classTypedCallback() {
    // A call through PureFixedApplier checks nothing, but every PureFixedFunction implements
    // Function.apply with a side-effect-free method.
    PureFixedApplier a = PurityFunctionalMethodRef::applyStatic;
    // :: error: [purity.methodref.functional.parameter]
    ImpureFixedApplier b = PurityFunctionalMethodRef::applyStatic;
  }

  @FunctionalInterface
  interface GenericConsumer<T> {
    void accept(T t);
  }

  @FunctionalInterface
  interface StringConsumer {
    void accept(String s);
  }

  /**
   * As a member of {@code Split<String>}, {@code GenericConsumer.accept} has the same signature as
   * {@code StringConsumer.accept}, but {@code Split} implements them with different methods.
   */
  static class Split<X> implements GenericConsumer<X>, StringConsumer {
    @Override
    @SideEffectFree
    public void accept(X x) {}

    @Override
    public void accept(String s) {}
  }

  /** Like {@link Split}, but not generic, so it implements both methods with one method. */
  static class Joined implements GenericConsumer<String>, StringConsumer {
    @Override
    public void accept(String s) {}
  }

  @SideEffectFree
  static void callStringConsumer(StringConsumer c) {
    c.accept("");
  }

  @FunctionalInterface
  interface GenericConsumerCaller<T extends GenericConsumer<String>> {
    @SideEffectFree
    void call(T t);
  }

  void splitImplementations() {
    // A call through GenericConsumerCaller checks the argument's implementation of
    // GenericConsumer.accept, but callStringConsumer runs Split.accept(String).
    // :: error: [purity.methodref.functional.parameter]
    GenericConsumerCaller<Split<String>> a = PurityFunctionalMethodRef::callStringConsumer;
    // Every Joined implements both methods with the method that the call checks.
    GenericConsumerCaller<Joined> b = PurityFunctionalMethodRef::callStringConsumer;
  }

  @FunctionalInterface
  interface GenericFunction<X> {
    String apply(X x);
  }

  @FunctionalInterface
  interface StringFunction {
    Object apply(String s);
  }

  /**
   * Every implementation of {@code GenericFunction<String>.apply} also implements {@code
   * StringFunction.apply}, though the two methods' erasures differ.
   */
  @FunctionalInterface
  interface FixedFunction extends GenericFunction<String>, StringFunction {}

  @SideEffectFree
  static boolean callStringFunction(StringFunction f) {
    return f.apply("x") == null;
  }

  @FunctionalInterface
  interface FixedMarkerCaller {
    @SideEffectFree
    <T extends FixedFunction & java.io.Serializable> boolean call(T f);
  }

  void intersectionWithMarker() {
    // The FixedFunction bound alone makes every argument implement both methods with one method,
    // so the marker bound does not prevent a call from checking StringFunction.apply.
    FixedMarkerCaller a = PurityFunctionalMethodRef::callStringFunction;
  }

  @FunctionalInterface
  interface SefObjectGetter {
    @SideEffectFree
    Object get();
  }

  /**
   * Every implementation of {@code ObjectGetter.get} also implements {@code SefObjectGetter.get}.
   */
  @FunctionalInterface
  interface PlainFirstGetter extends ObjectGetter, SefObjectGetter {}

  /** Like {@link PlainFirstGetter}, but with its superinterfaces in the other order. */
  @FunctionalInterface
  interface SefFirstGetter extends SefObjectGetter, ObjectGetter {}

  @FunctionalInterface
  interface PlainFirstGetterCaller {
    boolean call(PlainFirstGetter g);
  }

  @FunctionalInterface
  interface SefFirstGetterCaller {
    boolean call(SefFirstGetter g);
  }

  void siblingPurity(PlainFirstGetter p, SefFirstGetter s) {
    // A call checks nothing about its argument, but the argument's implementation of
    // ObjectGetter.get also implements SefObjectGetter.get, so it is side-effect-free.
    PlainFirstGetterCaller a = PurityFunctionalMethodRef::callObjectGetter;
    SefFirstGetterCaller b = PurityFunctionalMethodRef::callObjectGetter;
    callObjectGetter(p);
    callObjectGetter(s);
  }

  /** Callers must pass a side-effect-free getter. */
  @SideEffectFree
  static Object boundReferenceToParameter(ObjectGetter g) {
    // A call to PlainFirstGetter.get, which can run g.get, must be side-effect-free, and g.get is.
    PlainFirstGetter a = g::get;
    PlainFirstGetter b = () -> g.get();
    return a;
  }

  @SideEffectFree
  static Object boundReferenceToReassignedParameter(ObjectGetter g) {
    g = () -> null;
    // :: error: [purity.methodref]
    PlainFirstGetter a = g::get;
    return a;
  }

  @SideEffectFree
  static Object boundReferenceToLocal(ObjectGetter g) {
    ObjectGetter local = g;
    // :: error: [purity.methodref]
    PlainFirstGetter a = local::get;
    return a;
  }

  static Object boundReferenceInImpureMethod(ObjectGetter g) {
    // :: error: [purity.methodref]
    PlainFirstGetter a = g::get;
    return a;
  }

  void allocatedReceivers() {
    // The receiver is an instance of exactly SuperBase, which does not override ignores.
    UnannotatedApplier a = new SuperBase()::ignores;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier b = new SuperBase()::uses;
    // A cast does not change the receiver, which is still an instance of exactly SuperBase.
    UnannotatedApplier e = ((SuperBase) new SuperBase())::ignores;
    // The receiver is an instance of exactly FinalOverridingSub, whose override of ignores uses f.
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier f = ((SuperBase) new FinalOverridingSub())::ignores;
    // The receiver is an instance of an anonymous class that does not override ignores.
    UnannotatedApplier c = new SuperBase() {}::ignores;
    // The receiver is an instance of an anonymous class whose override of ignores uses f.
    UnannotatedApplier d =
        // :: error: [purity.methodref.functional.parameter]
        new SuperBase() {
              @Override
              int ignores(Function<String, Integer> f, String s) {
                return f.apply(s);
              }
            }
            ::ignores;
  }

  /** A final class with an interface, for use as the class bound of an intersection type. */
  static final class FinalSerializableSub extends SuperBase implements java.io.Serializable {}

  /** A generic method, whose bound receiver's type is a type variable with two bounds. */
  <R extends FinalSerializableSub & java.io.Serializable> void intersectionBoundReceivers(R sub) {
    // Every receiver is a FinalSerializableSub, the class bound of R.
    UnannotatedApplier a = sub::ignores;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier b = sub::uses;
  }

  @FunctionalInterface
  interface UnannotatedHasher {
    IntSupplier hasher(Function<String, Integer> f);
  }

  /** Refers to f's hashCode method, not to its functional method. */
  @SideEffectFree
  static IntSupplier hashCodeReference(Function<String, Integer> f) {
    return f::hashCode;
  }

  /** Refers to f's functional method. */
  @SideEffectFree
  static Supplier<Integer> applyReference(Function<String, Integer> f) {
    Supplier<Integer> result = () -> f.apply("");
    return result;
  }

  /** Refers to f's functional method with a method reference. */
  @SideEffectFree
  static Function<String, Integer> applyMethodReference(Function<String, Integer> f) {
    return f::apply;
  }

  @FunctionalInterface
  interface UnannotatedSupplierMaker {
    Supplier<Integer> make(Function<String, Integer> f);
  }

  @FunctionalInterface
  interface UnannotatedFunctionMaker {
    Function<String, Integer> make(Function<String, Integer> f);
  }

  void referencesToNonFunctionalMethods() {
    UnannotatedHasher a = PurityFunctionalMethodRef::hashCodeReference;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedSupplierMaker b = PurityFunctionalMethodRef::applyReference;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedFunctionMaker c = PurityFunctionalMethodRef::applyMethodReference;
  }

  /** Returns f, cast to a supertype; the cast does not call f. */
  @SideEffectFree
  static Object castAndReturn(Function<String, Integer> f) {
    return (Object) f;
  }

  /** Calls f's functional method through a cast. */
  @SideEffectFree
  static Object castAndCall(Function<String, Integer> f) {
    // :: error: [purity.call]
    return ((Function<String, Integer>) f).apply("");
  }

  @FunctionalInterface
  interface UnannotatedObjectMaker {
    Object make(Function<String, Integer> f);
  }

  void castsOfParameter() {
    UnannotatedObjectMaker a = PurityFunctionalMethodRef::castAndReturn;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedObjectMaker b = PurityFunctionalMethodRef::castAndCall;
  }

  static boolean enabled;

  /** Returns f or null; neither result of the conditional expression calls f. */
  @SideEffectFree
  static Object conditionalReturn(Function<String, Integer> f) {
    return enabled ? f : null;
  }

  /** Returns f through nested conditional expressions and a cast. */
  @SideEffectFree
  static Object nestedConditionalReturn(Function<String, Integer> f) {
    return enabled ? (enabled ? (Object) f : null) : f;
  }

  /** Returns f or null, through a cast of a conditional expression. */
  @SideEffectFree
  static Object castConditionalReturn(Function<String, Integer> f) {
    return (Object) (enabled ? f : null);
  }

  /** Calls f in a result of a cast conditional expression. */
  @SideEffectFree
  static Object castConditionalCall(Function<String, Integer> f) {
    return (Object) (enabled ? f.apply("") : null);
  }

  /** Calls f in a result of a conditional expression. */
  @SideEffectFree
  static Object conditionalCall(Function<String, Integer> f) {
    return enabled ? f.apply("") : null;
  }

  /** Calls f in the condition of a conditional expression. */
  @SideEffectFree
  static Object conditionalCallInCondition(Function<String, Integer> f) {
    return f.apply("") == 0 ? f : null;
  }

  void conditionalsOfParameter() {
    UnannotatedObjectMaker a = PurityFunctionalMethodRef::conditionalReturn;
    UnannotatedObjectMaker b = PurityFunctionalMethodRef::nestedConditionalReturn;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedObjectMaker c = PurityFunctionalMethodRef::conditionalCall;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedObjectMaker d = PurityFunctionalMethodRef::conditionalCallInCondition;
    UnannotatedObjectMaker e = PurityFunctionalMethodRef::castConditionalReturn;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedObjectMaker g = PurityFunctionalMethodRef::castConditionalCall;
  }

  /** Calls a method other than f's functional method on a conditional expression. */
  @SideEffectFree
  static Object conditionalReceiver(Function<String, Integer> f) {
    return (enabled ? f : null).hashCode();
  }

  /** Calls f in the condition of a receiver of a call to a method other than apply. */
  @SideEffectFree
  static Object conditionalReceiverCallInCondition(Function<String, Integer> f) {
    return (f.apply("") == 0 ? f : null).hashCode();
  }

  /** Refers to a method other than f's functional method, through a conditional expression. */
  @SideEffectFree
  static IntSupplier conditionalQualifier(Function<String, Integer> f) {
    return (enabled ? f : null)::hashCode;
  }

  void conditionalReceiversOfParameter() {
    UnannotatedObjectMaker a = PurityFunctionalMethodRef::conditionalReceiver;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedObjectMaker b = PurityFunctionalMethodRef::conditionalReceiverCallInCondition;
    UnannotatedHasher c = PurityFunctionalMethodRef::conditionalQualifier;
  }

  /**
   * Calls f's implementation of {@code PlainFunction.apply} by invoking {@code Function.apply},
   * which {@code PlainFunction.apply} overrides.
   */
  @SideEffectFree
  static Object superinterfaceCall(PlainFunction f) {
    // :: error: [purity.call]
    return ((Function<String, Integer>) (enabled ? f : null)).apply("");
  }

  /** Refers to {@code Function.apply}, which {@code PlainFunction.apply} overrides. */
  @SideEffectFree
  static Function<String, Integer> superinterfaceReference(PlainFunction f) {
    return ((Function<String, Integer>) f)::apply;
  }

  /** Calls a method of a superinterface that is not a functional method. */
  @SideEffectFree
  static Object superinterfaceHashCode(PlainFunction f) {
    return ((Function<String, Integer>) f).hashCode();
  }

  @FunctionalInterface
  interface UnannotatedPlainMaker {
    Object make(PlainFunction f);
  }

  void superinterfaceMethodsOfParameter() {
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedPlainMaker a = PurityFunctionalMethodRef::superinterfaceCall;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedPlainMaker b = PurityFunctionalMethodRef::superinterfaceReference;
    UnannotatedPlainMaker c = PurityFunctionalMethodRef::superinterfaceHashCode;
  }

  static int mode;

  /** Returns f or null through a switch expression; no result expression calls f. */
  @SideEffectFree
  static Object switchReturn(Function<String, Integer> f) {
    return switch (mode) {
      case 0 -> f;
      case 1 -> {
        yield f;
      }
      default -> null;
    };
  }

  /** Calls f in a yield value of a switch expression. */
  @SideEffectFree
  static Object switchYieldCall(Function<String, Integer> f) {
    return switch (mode) {
      case 0 -> f;
      default -> {
        yield f.apply("");
      }
    };
  }

  /** Calls f in the selector of a switch expression. */
  @SideEffectFree
  static Object switchSelectorCall(Function<String, Integer> f) {
    return switch (f.apply("")) {
      case 0 -> f;
      default -> null;
    };
  }

  void switchesOfParameter() {
    UnannotatedObjectMaker a = PurityFunctionalMethodRef::switchReturn;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedObjectMaker b = PurityFunctionalMethodRef::switchYieldCall;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedObjectMaker c = PurityFunctionalMethodRef::switchSelectorCall;
  }

  /** Returns a lambda whose expression body is f; neither the lambda nor its body calls f. */
  @SideEffectFree
  static Supplier<Function<String, Integer>> deferExpression(Function<String, Integer> f) {
    return () -> f;
  }

  /** Returns a lambda whose block body returns f. */
  @SideEffectFree
  static Supplier<Function<String, Integer>> deferBlock(Function<String, Integer> f) {
    return () -> {
      return f;
    };
  }

  /** Returns a lambda whose expression body calls f. */
  @SideEffectFree
  static Supplier<Integer> deferCall(Function<String, Integer> f) {
    return () -> f.apply("");
  }

  @FunctionalInterface
  interface UnannotatedDeferrer {
    Supplier<Function<String, Integer>> defer(Function<String, Integer> f);
  }

  void lambdasReturningParameter() {
    UnannotatedDeferrer a = PurityFunctionalMethodRef::deferExpression;
    UnannotatedDeferrer b = PurityFunctionalMethodRef::deferBlock;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedSupplierMaker c = PurityFunctionalMethodRef::deferCall;
  }

  /** A plain type test of f does not call its functional method. */
  @SideEffectFree
  static int typeTest(Function<String, Integer> f, String s) {
    return f instanceof java.io.Serializable ? 1 : 0;
  }

  /** A binding pattern gives f another name, so it is treated as a use. */
  @SideEffectFree
  static int typeTestWithBinding(Function<String, Integer> f, String s) {
    return f instanceof java.io.Serializable ser ? ser.hashCode() : 0;
  }

  void typeTests() {
    UnannotatedApplier a = PurityFunctionalMethodRef::typeTest;
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier b = PurityFunctionalMethodRef::typeTestWithBinding;
  }

  @FunctionalInterface
  interface ObjectGetterRunner<T extends ObjectGetter> {
    @SideEffectFree
    boolean run(T g);
  }

  /**
   * Overrides a method whose parameter's type is a type variable whose upper bound is ObjectGetter.
   * Every argument is a BothGetter, whose implementation of StringGetter.get is also its
   * implementation of ObjectGetter.get, which a call through ObjectGetterRunner.run checks.
   */
  static class BothGetterRunner implements ObjectGetterRunner<BothGetter> {
    @Override
    @SideEffectFree
    public boolean run(BothGetter g) {
      return g.get() == null;
    }
  }
}
