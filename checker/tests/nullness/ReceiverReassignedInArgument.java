import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.framework.qual.DoesNotUnrefineReceiver;

// A call's receiver is evaluated before its arguments.  If an argument reassigns the receiver
// expression, then normal completion of the call does not show that the receiver expression is
// non-null afterward.  Likewise for an argument that a later argument reassigns.
// ReceiverRefinementInCatch.java contains more such tests.
public class ReceiverReassignedInArgument {

  @Nullable ReceiverReassignedInArgument f;

  void take(@Nullable Object o) {}

  @SideEffectFree
  void sefTake(@Nullable Object o) {}

  void assignInNestedArgument() {
    ReceiverReassignedInArgument r = new ReceiverReassignedInArgument();
    r.take(String.valueOf(r = null));
    // :: error: (dereference.of.nullable)
    r.toString();
  }

  // The receiver is not refined while the arguments are evaluated.
  void dereferenceInArgument(@Nullable ReceiverReassignedInArgument r) {
    // :: error: (dereference.of.nullable)
    r.equals(
        // :: error: (dereference.of.nullable)
        r.hashCode());
  }

  // The argument assigns a non-null value to the receiver expression.
  void assignNonNullInArgument(@Nullable Object r, Object nn) {
    // :: error: (dereference.of.nullable)
    r.equals(r = nn);
    r.toString();
  }

  int count;

  // The argument assigns a field that is not the receiver expression or part of it.
  void assignOtherFieldInArgument() {
    // :: error: (dereference.of.nullable)
    f.sefTake(count = 1);
    f.toString();
  }

  // The argument assigns the same field of an object that might be `this`.
  void assignAliasedFieldInArgument(ReceiverReassignedInArgument other) {
    // :: error: (dereference.of.nullable)
    f.sefTake(other.f = null);
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  // The argument assigns an element of an int[], which cannot be the same array as `items`.
  void assignPrimitiveArrayElementInArgument(
      @Nullable ReceiverReassignedInArgument[] items, int[] counts) {
    // :: error: (dereference.of.nullable)
    items[0].sefTake(counts[0]++);
    items[0].toString();
  }

  // The argument assigns an element of the receiver's array, which might be the receiver.
  void assignSameArrayElementInArgument(
      @Nullable ReceiverReassignedInArgument[] items,
      @Nullable ReceiverReassignedInArgument[] others) {
    // :: error: (dereference.of.nullable)
    items[0].sefTake(others[0] = null);
    // :: error: (dereference.of.nullable)
    items[0].toString();
  }

  // Evaluating the argument does not execute the lambda body, and a side-effect-free method does
  // not execute it either.
  void assignInLambdaBody() {
    // :: error: (dereference.of.nullable)
    f.sefTake((Runnable) () -> f = null);
    f.toString();
  }

  // Evaluating the argument executes the anonymous class's initializer.
  void assignInAnonymousClassInitializer() {
    // :: error: (dereference.of.nullable)
    f.sefTake(
        new Object() {
          {
            f = null;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  @SideEffectFree
  void sefTake2(Object first, @Nullable Object second) {}

  // A later argument reassigns an earlier argument that is passed to a non-null parameter.
  void assignEarlierArgument() {
    ReceiverReassignedInArgument r = new ReceiverReassignedInArgument();
    r.sefTake2(r, r = null);
    // :: error: (dereference.of.nullable)
    r.toString();
  }

  // Without reassignment, an argument passed to a non-null parameter is non-null afterward.
  void noReassignment(@Nullable Object q) {
    // :: error: (argument)
    sefTake2(q, null);
    q.toString();
  }

  // A toString() method that reassigns the field f.  It overrides Object.toString(), which is
  // annotated @SideEffectFree, and purity annotations are inherited.  So the Checker Framework
  // reports the field assignment and treats Mutator.toString() as side-effect-free elsewhere.
  class Mutator {
    @Override
    public String toString() {
      // :: error: (purity.assign.field)
      f = null;
      return "";
    }
  }

  class SefToString {
    @Override
    @SideEffectFree
    public String toString() {
      return "";
    }
  }

  // String concatenation implicitly invokes Mutator.toString().  The checker trusts its inherited
  // @SideEffectFree annotation (and reports the violation at its declaration), so f is refined.
  void stringConcatenationInArgument(Mutator m) {
    // :: error: (dereference.of.nullable)
    f.sefTake("" + m);
    f.toString();
  }

  // `s += m` implicitly invokes Mutator.toString(), which the checker treats as side-effect-free.
  void stringCompoundAssignmentInArgument(Mutator m, String s) {
    // :: error: (dereference.of.nullable)
    f.sefTake(s += m);
    f.toString();
  }

  // String concatenation of an operand whose toString() is side-effect-free.
  void sefStringConcatenationInArgument(SefToString o, int i) {
    // :: error: (dereference.of.nullable)
    f.sefTake("" + o + i);
    f.toString();
  }

  @Target(ElementType.TYPE_USE)
  @interface TypeUseAnno {
    int value();
  }

  // An annotation's element-value pair, such as `value = 1`, is not an assignment.
  void annotationInArgument(Object r, @Nullable Object other) {
    r.equals((@TypeUseAnno(value = 1) Object) other);
    r.toString();
  }

  void sideEffect() {}

  @DoesNotUnrefineReceiver("allcheckers")
  void doesNotUnrefineReceiver() {}

  @DoesNotUnrefineReceiver("allcheckers")
  void doesNotUnrefineReceiver(@Nullable Object o) {}

  // The method does not unrefine its receiver, so normal completion shows that f is non-null.
  void doesNotUnrefineReceiverField() {
    // :: error: (dereference.of.nullable)
    f.doesNotUnrefineReceiver();
    f.toString();
  }

  void sideEffectField() {
    // :: error: (dereference.of.nullable)
    f.sideEffect();
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  // An argument that reassigns the receiver blocks the refinement, even if the method does not
  // unrefine its receiver.
  void doesNotUnrefineReceiverArgumentReassigns() {
    // :: error: (dereference.of.nullable)
    f.doesNotUnrefineReceiver(f = null);
    // :: error: (dereference.of.nullable)
    f.toString();
  }
}
