import java.lang.reflect.Array;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// The effects of the code in a comparison determine which operands the comparison refines.
public class ComparisonCallEffects {

  @Nullable Object item;

  int counter;

  @SideEffectsOnly("this.counter")
  Object next() {
    counter++;
    return new Object();
  }

  @SideEffectsOnly("this.item")
  Object clearItem() {
    item = null;
    return new Object();
  }

  // A call that side-effects only `this.counter` does not change `this.item`.
  void sideEffectsOnlyOtherField() {
    if (item == next()) {
      item.toString();
    }
  }

  @SideEffectsOnly("this.counter")
  int nextInt() {
    return counter++;
  }

  @SideEffectsOnly("this.counter")
  Integer nextInteger() {
    return counter++;
  }

  @Pure
  static Object token(long l) {
    return "";
  }

  // The value of the call is widened, as an argument to `token`.
  void sideEffectsOnlyOtherFieldWidened() {
    if (item == token(nextInt())) {
      item.toString();
    }
  }

  // The value of the call is unboxed and widened.
  void sideEffectsOnlyOtherFieldUnboxed() {
    if (item == token(nextInteger())) {
      item.toString();
    }
  }

  // Not side-effect-free.
  boolean clear() {
    item = null;
    return true;
  }

  @Pure
  static Object token(boolean b) {
    return "";
  }

  static final boolean DEBUG = false;

  // Java does not evaluate the right operand of `&&` when the left operand is the constant false.
  void shortCircuitAndNotEvaluated() {
    if (item == token(DEBUG && clear())) {
      item.toString();
    }
  }

  // Java does not evaluate the right operand of `||` when the left operand is the constant true.
  void shortCircuitOrNotEvaluated() {
    if (item == token(!DEBUG || clear())) {
      item.toString();
    }
  }

  // Java might evaluate the right operand of `&&`.
  void shortCircuitAndEvaluated(boolean b) {
    if (item == token(b && clear())) {
      // :: error: [dereference.of.nullable]
      item.toString();
    }
  }

  // Java does not evaluate the arm of a conditional expression that a constant condition does not
  // select.
  void constantConditionalUnselectedArm() {
    if (item == token(DEBUG ? clear() : false)) {
      item.toString();
    }
    if (item == token(!DEBUG ? false : clear())) {
      item.toString();
    }
  }

  // Java evaluates the arm of a conditional expression that a constant condition selects.
  void constantConditionalSelectedArm() {
    if (item == token(!DEBUG ? clear() : false)) {
      // :: error: [dereference.of.nullable]
      item.toString();
    }
  }

  // Java might evaluate either arm of a conditional expression whose condition is not a constant.
  void conditionalEitherArm(boolean b) {
    if (item == token(b ? false : clear())) {
      // :: error: [dereference.of.nullable]
      item.toString();
    }
  }

  // A call that side-effects `this.item` might change it after the left operand reads it.
  void sideEffectsOnlySameField() {
    if (item == clearItem()) {
      // :: error: [dereference.of.nullable]
      item.toString();
    }
  }

  static @Nullable Object staticItem;

  // Not side-effect-free.
  ComparisonCallEffects qualify() {
    return this;
  }

  // The qualifier of a static field access is evaluated before the field is read.
  void staticFieldWithImpureQualifier() {
    if (qualify().staticItem != null) {
      staticItem.toString();
    }
  }

  void assignedStaticFieldWithImpureQualifier() {
    Object y;
    if ((y = qualify().staticItem) != null) {
      staticItem.toString();
      y.toString();
    }
  }

  static class Holder {
    @Nullable Object item;
  }

  static Holder holder = new Holder();

  // The qualifier of a static field is evaluated before any field in the chain is read.
  void fieldOfStaticFieldWithImpureQualifier() {
    if (qualify().holder.item != null) {
      ComparisonCallEffects.holder.item.toString();
    }
  }

  void assignedFieldOfStaticFieldWithImpureQualifier() {
    Object y;
    if ((y = qualify().holder.item) != null) {
      ComparisonCallEffects.holder.item.toString();
      y.toString();
    }
  }

  static @Nullable Object[] items = new @Nullable Object[] {null};

  // The qualifier of a static field is evaluated before the field and the array element are read.
  void elementOfStaticFieldWithImpureQualifier() {
    if (qualify().items[0] != null) {
      ComparisonCallEffects.items[0].toString();
    }
  }

  void assignedElementOfStaticFieldWithImpureQualifier() {
    Object y;
    if ((y = qualify().items[0]) != null) {
      ComparisonCallEffects.items[0].toString();
      y.toString();
    }
  }

  // The right operand is evaluated after the array element is read.
  void elementOfStaticFieldWithImpureRightOperand() {
    if (qualify().items[0] == qualify()) {
      // :: error: [dereference.of.nullable]
      ComparisonCallEffects.items[0].toString();
    }
  }

  @Pure
  static @Nullable Object staticGet() {
    return staticItem;
  }

  // The qualifier of a static method call is evaluated before the method reads anything.
  void staticCallWithImpureQualifier() {
    if (qualify().staticGet() != null) {
      ComparisonCallEffects.staticGet().toString();
    }
  }

  void assignedStaticCallWithImpureQualifier() {
    Object y;
    if ((y = qualify().staticGet()) != null) {
      ComparisonCallEffects.staticGet().toString();
      y.toString();
    }
  }

  @Pure
  static @Nullable Object staticEcho(@Nullable Object o) {
    return o;
  }

  // The qualifier of a static method call is evaluated before the arguments, so its write to an
  // argument does not change the value of the call.
  void assignedStaticCallWithQualifierThatWritesArgument(
      @Nullable ComparisonCallEffects arg, ComparisonCallEffects replacement) {
    Object y;
    if (null != (y = (arg = replacement).staticEcho(arg))) {
      ComparisonCallEffects.staticEcho(arg).toString();
      y.toString();
    }
  }

  // The right operand is evaluated after the static field is read.
  void staticFieldWithImpureRightOperand() {
    if (staticItem == qualify()) {
      // :: error: [dereference.of.nullable]
      staticItem.toString();
    }
  }

  static int count;

  interface Echo {
    // Increments `ComparisonCallEffects.count`.
    @Deterministic
    @SideEffectsOnly("ComparisonCallEffects.count")
    @Nullable Object echo(@Nullable Object x);
  }

  // The writes of a call precede its result, so they do not change it.
  void callResult(Echo e, @Nullable Object x) {
    if (e.echo(x) != null) {
      e.echo(x).toString();
    }
  }

  // Likewise when the call is the right-hand side of an assignment.
  void assignedCallResult(Echo e, @Nullable Object x) {
    Object y;
    if ((y = e.echo(x)) != null) {
      e.echo(x).toString();
      y.toString();
    }
  }

  static class Cursor {
    @Nullable Object value;

    // Not side-effect-free.
    @Deterministic
    @Nullable Object read() {
      return value;
    }
  }

  Cursor current = new Cursor();

  interface CursorSource {
    // Increments `ComparisonCallEffects.count`.
    @Deterministic
    @SideEffectsOnly("ComparisonCallEffects.count")
    Cursor cursor();
  }

  // The writes of a call that is the receiver of a field access precede the read of the field.
  // They do not change the receiver of the call, so a later evaluation of the call returns the same
  // object.
  void fieldOfCallResult(CursorSource s) {
    if (s.cursor().value != null) {
      s.cursor().value.toString();
    }
  }

  static Cursor sharedCursor = new Cursor();

  static class Counter {
    static int count;
  }

  // Might increment `Counter.count`.  `Counter` is a different class than `ComparisonCallEffects`,
  // because a store conservatively assumes that a write to a static field of a class might change
  // the value of a call to a static method of the same class.
  @Deterministic
  @SideEffectsOnly("Counter.count")
  static Cursor shared() {
    return sharedCursor;
  }

  static final class Token {
    int count;
  }

  static class OpenToken {
    int count;
  }

  static final class LabelHolder {
    @Nullable String label;
  }

  @SideEffectsOnly("#1")
  static Object touch(Token token, Object witness) {
    token.count++;
    return witness;
  }

  @SideEffectsOnly("#1")
  static Object touchOpen(OpenToken token, Object witness) {
    token.count++;
    return witness;
  }

  // `touch` modifies only `token`, which refers to no other object, so it cannot change `h.label`.
  void effectOnClosedObject(LabelHolder h, Token token, Object witness) {
    if (h.label == touch(token, witness)) {
      h.label.toString();
    }
  }

  // An object of a subclass of `OpenToken` might refer to `h`.
  void effectOnOpenObject(LabelHolder h, OpenToken token, Object witness) {
    if (h.label == touchOpen(token, witness)) {
      // :: error: [dereference.of.nullable]
      h.label.toString();
    }
  }

  // `State` is final and has no instance fields, but its static fields refer to mutable objects.
  static final class State {
    static LabelHolder root = new LabelHolder();
    static @Nullable Object[] row = {null};
  }

  @SideEffectsOnly("ComparisonCallEffects.State.class")
  static Object clearState(Object witness) {
    State.root.label = null;
    State.row[0] = null;
    return witness;
  }

  // `h` might be `State.root`.
  void effectOnClassReachesField(LabelHolder h, Object witness) {
    if (h.label == clearState(witness)) {
      // :: error: [dereference.of.nullable]
      h.label.toString();
    }
  }

  // `a` might be `State.row`.
  void effectOnClassReachesElement(@Nullable Object[] a, Object witness) {
    if (a[0] == clearState(witness)) {
      // :: error: [dereference.of.nullable]
      a[0].toString();
    }
  }

  @SideEffectsOnly("ComparisonCallEffects.Counter.class")
  static Object countAndReturn(Object witness) {
    Counter.count++;
    return witness;
  }

  // The only static field of `Counter` is an `int`, through which the call reaches no object.
  void effectOnClassReachesNoObject(LabelHolder h, @Nullable Object[] a, Object witness) {
    if (h.label == countAndReturn(witness)) {
      h.label.toString();
    }
    if (a[0] == countAndReturn(witness)) {
      a[0].toString();
    }
  }

  static final LabelHolder GLOBAL = new LabelHolder();

  // `OwnedToken` has no field that refers to a mutable object, but `owner()` returns one.
  static final class OwnedToken {
    int count;

    @Pure
    LabelHolder owner() {
      return GLOBAL;
    }
  }

  interface Owned {
    @Pure
    default LabelHolder owner() {
      return GLOBAL;
    }
  }

  static final class InheritingToken implements Owned {
    int count;
  }

  // The annotation permits this side effect, because `token.owner()` is assumed to be reached
  // through `token`.
  @SideEffectsOnly("#1")
  static Object clearOwner(OwnedToken token, Object witness) {
    token.owner().label = null;
    return witness;
  }

  @SideEffectsOnly("#1")
  static Object clearInheritedOwner(InheritingToken token, Object witness) {
    token.owner().label = null;
    return witness;
  }

  // `h` might be `GLOBAL`.
  void effectThroughGetter(LabelHolder h, OwnedToken token, Object witness) {
    if (h.label == clearOwner(token, witness)) {
      // :: error: [dereference.of.nullable]
      h.label.toString();
    }
  }

  void effectThroughInheritedGetter(LabelHolder h, InheritingToken token, Object witness) {
    if (h.label == clearInheritedOwner(token, witness)) {
      // :: error: [dereference.of.nullable]
      h.label.toString();
    }
  }

  // `GetterState` has no static field, but its static method returns a mutable object.
  static final class GetterState {
    @Pure
    static LabelHolder owner() {
      return GLOBAL;
    }
  }

  @SideEffectsOnly("ComparisonCallEffects.GetterState.class")
  static Object clearStaticOwner(Object witness) {
    GetterState.owner().label = null;
    return witness;
  }

  void effectThroughStaticGetter(LabelHolder h, Object witness) {
    if (h.label == clearStaticOwner(witness)) {
      // :: error: [dereference.of.nullable]
      h.label.toString();
    }
  }

  static class Relabeler {
    @Nullable Token token;

    @SideEffectsOnly("this.token")
    Object replaceToken(Object witness) {
      token = null;
      return witness;
    }
  }

  @SideEffectsOnly("#1")
  static void touchToken(@Nullable Token token) {}

  // The call to `touchToken` side-effects the object `r.token`, but the call to `replaceToken`
  // reassigns the field `r.token`.
  void sameFieldAsObjectAndAsLocation(Relabeler r, Object witness) {
    touchToken(r.token);
    if (r.token == r.replaceToken(witness)) {
      // :: error: [dereference.of.nullable]
      r.token.toString();
    }
  }

  // As for `fieldOfCallResult`, but the call is to a static method.
  void fieldOfStaticCallResult() {
    if (ComparisonCallEffects.shared().value != null) {
      ComparisonCallEffects.shared().value.toString();
    }
  }

  // Likewise when the field access is the right-hand side of an assignment.
  void assignedFieldOfCallResult(CursorSource s) {
    Object saved;
    if ((saved = s.cursor().value) != null) {
      s.cursor().value.toString();
      saved.toString();
    }
  }

  interface ArraySource {
    // Increments `ComparisonCallEffects.count`.
    @Deterministic
    @SideEffectsOnly("ComparisonCallEffects.count")
    @Nullable Object[] array();
  }

  // The writes of a call that is the array of an array access precede the read of the element.
  void elementOfCallResult(ArraySource s) {
    if (s.array()[0] != null) {
      s.array()[0].toString();
    }
  }

  void assignedElementOfCallResult(ArraySource s) {
    Object saved;
    if ((saved = s.array()[0]) != null) {
      s.array()[0].toString();
      saved.toString();
    }
  }

  // The right operand changes the index after the left operand reads the element.
  void elementOfCallResultChangedIndex(ArraySource s, int i) {
    if (s.array()[i] == nonNull(i = 0)) {
      // :: error: [dereference.of.nullable]
      s.array()[i].toString();
    }
  }

  // The first call to `read()` might reassign `current`, so the second call might be on a
  // different object.
  void repeatedCallMightChangeItsReceiver() {
    if (current.read() != null) {
      // :: error: [dereference.of.nullable]
      current.read().toString();
    }
  }

  @Pure
  static @Nullable Object lookup(int i) {
    return i == 2 ? null : "";
  }

  @Pure
  static Object nonNull(int i) {
    return "";
  }

  // The length of a fresh array depends only on its dimension.
  void freshArrayLength() {
    if (lookup(new int[1].length) != null) {
      lookup(new int[1].length).toString();
    }
  }

  @Pure
  static @Nullable Object lookupArray(int[] a) {
    return (System.identityHashCode(a) & 1) == 0 ? "" : null;
  }

  // Each evaluation of `new int[1]` creates a different array.
  void freshArrayIdentity() {
    if (lookupArray(new int[1]) != null) {
      // :: error: [dereference.of.nullable]
      lookupArray(new int[1]).toString();
    }
  }

  // Each evaluation of `new int[1][1]` creates a different subarray.
  void freshSubarrayIdentity() {
    // :: error: [new.array]
    if (lookupArray((new int[1][1])[0]) != null) {
      // :: error: [dereference.of.nullable] :: error: [new.array]
      lookupArray((new int[1][1])[0]).toString();
    }
    @Nullable Object o;
    // :: error: [new.array]
    if ((o = lookupArray((new int[1][1])[0])) != null) {
      o.toString();
      // :: error: [dereference.of.nullable] :: error: [new.array]
      lookupArray((new int[1][1])[0]).toString();
    }
  }

  @Pure
  static @Nullable Object lookupNullableArray(int @Nullable [] a) {
    return (System.identityHashCode(a) & 1) == 0 ? "" : null;
  }

  // `new int[1][]` creates no row:  each element is null on each evaluation.
  void freshUnallocatedSubarray() {
    // :: error: [new.array]
    if (lookupNullableArray((new int[1][])[0]) != null) {
      // :: error: [new.array]
      lookupNullableArray((new int[1][])[0]).toString();
    }
  }

  // An element of a fresh array depends only on the initializers and the index.
  void freshArrayElement() {
    if (lookup(new int[] {1}[0]) != null) {
      lookup(new int[] {1}[0]).toString();
    }
  }

  // The right operand changes an initializer of the array in the left operand.
  void freshArrayElementChangedInitializer(int n) {
    if (lookup(new int[] {n}[0]) == nonNull(n = 2)) {
      // :: error: [dereference.of.nullable]
      lookup(new int[] {n}[0]).toString();
    }
  }

  // The right operand changes an initializer that the constant index does not select.
  void freshArrayElementChangedUnselectedInitializer(int n) {
    if (lookup(new int[] {0, n}[0]) == nonNull(n = 1)) {
      lookup(new int[] {0, n}[0]).toString();
    }
  }

  // The right operand changes the initializer that the constant index selects.
  void freshArrayElementChangedSelectedInitializer(int n) {
    if (lookup(new int[] {0, n}[1]) == nonNull(n = 2)) {
      // :: error: [dereference.of.nullable]
      lookup(new int[] {0, n}[1]).toString();
    }
  }

  // The right operand changes the dimension of the array in the left operand.
  void freshArrayLengthChangedDimension(int n) {
    if (lookup(new int[n].length) == nonNull(n = 2)) {
      // :: error: [dereference.of.nullable]
      lookup(new int[n].length).toString();
    }
  }

  // The length of a fresh array does not depend on the values of its initializers.
  void freshArrayGetLengthChangedInitializer(int n) {
    if (lookup(Array.getLength(new int[] {n})) == nonNull(n = 1)) {
      lookup(Array.getLength(new int[] {n})).toString();
    }
  }

  // The right operand changes the dimension of the array in the left operand.
  void freshArrayGetLengthChangedDimension(int n) {
    if (lookup(Array.getLength(new int[n])) == nonNull(n = 2)) {
      // :: error: [dereference.of.nullable]
      lookup(Array.getLength(new int[n])).toString();
    }
  }

  @Pure
  static @Nullable Object lookupString(String s) {
    return (System.identityHashCode(s) & 1) == 0 ? "" : null;
  }

  // Each evaluation of `prefix + "x"` creates a different string.
  void freshStringIdentity(String prefix) {
    if (lookupString(prefix + "x") != null) {
      // :: error: [dereference.of.nullable]
      lookupString(prefix + "x").toString();
    }
    Object o;
    if ((o = lookupString(prefix + "x")) != null) {
      o.toString();
      // :: error: [dereference.of.nullable]
      lookupString(prefix + "x").toString();
    }
  }

  static final String CONSTANT = "c";

  // A constant expression denotes the same interned string at each evaluation.
  void constantStringIdentity() {
    if (lookupString(CONSTANT + "x") != null) {
      lookupString(CONSTANT + "x").toString();
    }
  }

  // The length of a fresh string depends only on its characters.
  void freshStringLength(String prefix) {
    if (lookup((prefix + "x").length()) != null) {
      lookup((prefix + "x").length()).toString();
    }
    if (lookup((prefix + "x" + "y").length()) != null) {
      lookup((prefix + "x" + "y").length()).toString();
    }
  }

  // The right operand changes an operand of the concatenation in the left operand.
  void freshStringLengthChangedOperand(int n) {
    if (lookup(("x" + n).length()) == nonNull(n = 10)) {
      // :: error: [dereference.of.nullable]
      lookup(("x" + n).length()).toString();
    }
  }
}
