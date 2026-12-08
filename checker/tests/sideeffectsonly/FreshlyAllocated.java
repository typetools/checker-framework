// Modifying an object that the method being checked created is not a side effect that is visible
// to the caller, because the object did not exist before the call.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class FreshlyAllocated {

  static class Box {
    List<String> contents;
    Box nested;

    @SideEffectsOnly("this")
    Box() {}

    @SideEffectsOnly("this")
    void clearNested() {
      nested.contents = null;
    }
  }

  @SideEffectsOnly("this")
  void modifiesFreshObject() {
    List<String> fresh = new ArrayList<>();
    fresh.add("x");
  }

  // The value of a `new` expression is also an object that this method created, whether the call
  // is made on it or it is passed to the call.
  @SideEffectsOnly("this")
  void modifiesNewObject() {
    new ArrayList<String>().add("x");
  }

  @SideEffectsOnly("this")
  void passesNewObject() {
    modifies(new ArrayList<String>());
  }

  @SideEffectsOnly("#1")
  void modifies(List<String> l) {
    l.add("x");
  }

  // So is an array that a `new` expression creates, or that the call site creates out of the
  // arguments to a varargs formal parameter.
  @SideEffectsOnly("this")
  void passesNewArray() {
    modifiesArray(new String[1]);
  }

  @SideEffectsOnly("this")
  void passesVarargs() {
    modifiesVarargs("a", "b");
  }

  @SideEffectsOnly("this")
  void passesExistingArray(String[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifiesVarargs(a);
  }

  @SideEffectsOnly("#1")
  void modifiesArray(String[] a) {
    a[0] = "x";
  }

  @SideEffectsOnly("#1")
  void modifiesVarargs(String... a) {
    a[0] = "x";
  }

  // Assigning to a field of a freshly created object is not visible to the caller either.
  @SideEffectsOnly("this")
  void assignsFieldOfFreshObject() {
    Box fresh = new Box();
    fresh.contents = null;
  }

  // Only the fresh object's own fields are exempt. `fresh.nested` may be an object that existed
  // before the call.
  @SideEffectsOnly("this")
  void assignsFieldOfFieldOfFreshObject(Box other) {
    Box fresh = new Box();
    fresh.nested = other;
    // :: error: (purity.incorrect.sideeffectsonly)
    fresh.nested.contents = null;
  }

  // A cast, a conditional expression, or `null` does not stop a variable from being fresh.
  @SideEffectsOnly("this")
  void conditionalFreshOrNull(boolean b) {
    List<String> fresh = b ? new ArrayList<>() : null;
    if (fresh != null) {
      fresh.add("x");
    }
    List<String> cast = (List<String>) new ArrayList<String>();
    cast.add("x");
  }

  @SideEffectsOnly("this")
  void conditionalFreshOrParameter(boolean b, List<String> a) {
    List<String> maybeFresh = b ? new ArrayList<>() : a;
    // :: error: (purity.incorrect.sideeffectsonly)
    maybeFresh.add("x");
  }

  @SideEffectsOnly("#1")
  static void clearsNested(Box b) {
    b.nested.contents = null;
  }

  // Storing a pre-existing object into a field of a fresh object makes the fresh object hold it, so
  // a callee that modifies the fresh object might modify the pre-existing one.
  @SideEffectsOnly("this")
  void passesFreshObjectHoldingParameter(Box other) {
    Box fresh = new Box();
    fresh.nested = other;
    // :: error: (purity.incorrect.sideeffectsonly)
    clearsNested(fresh);
  }

  @SideEffectsOnly("this")
  void callsMethodOfFreshObjectHoldingParameter(Box other) {
    Box fresh = new Box();
    fresh.nested = other;
    // :: error: (purity.incorrect.sideeffectsonly)
    fresh.clearNested();
  }

  @SideEffectsOnly("this")
  void passesFreshObjectHoldingFreshObject() {
    Box fresh = new Box();
    fresh.nested = new Box();
    clearsNested(fresh);
  }

  // A store through another variable that holds the same object affects the fresh variable too.
  @SideEffectsOnly("this")
  void storesThroughAlias(Box other) {
    Box fresh = new Box();
    Box alias = fresh;
    alias.nested = other;
    // :: error: (purity.incorrect.sideeffectsonly)
    clearsNested(fresh);
  }

  // A variable that is assigned only fresh variables also holds an object that this method created.
  @SideEffectsOnly("this")
  void aliasOfFreshObject() {
    List<String> fresh = new ArrayList<>();
    List<String> alias = fresh;
    alias.add("x");
  }

  // A variable that is assigned a variable that is not fresh is not fresh either.
  @SideEffectsOnly("this")
  void aliasOfAliasOfParameter(List<String> a) {
    List<String> fresh = new ArrayList<>();
    List<String> alias = fresh;
    List<String> notFresh = a;
    alias = notFresh;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.add("x");
    // fresh is still fresh, and adding to it is permitted.
    fresh.add("x");
  }

  // A variable that is also assigned something other than a `new` expression is not known to hold
  // an object that this method created.
  @SideEffectsOnly("this")
  void reassignedFromParameter(List<String> a) {
    List<String> maybeFresh = new ArrayList<>();
    maybeFresh = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    maybeFresh.add("x");
  }

  // Storing the fresh object into pre-existing state is itself a side effect, which is reported
  // unless the annotation covers it.  Furthermore, once `fresh` has been passed to a call along
  // with
  // a pre-existing object, its contents might reach that object, so a second call that modifies
  // `fresh` is reported too.
  @SideEffectsOnly("this")
  void freshObjectEscapes(List<List<String>> a) {
    List<String> fresh = new ArrayList<>();
    // :: error: (purity.incorrect.sideeffectsonly)
    a.add(fresh);
    // :: error: (purity.incorrect.sideeffectsonly)
    fresh.add("x");
  }

  // Assigning to an element of a fresh array does not change what the array variable holds.
  @SideEffectsOnly("this")
  void assignsElementOfFreshArray(boolean b, Box other) {
    Box[] scratch = b ? new Box[1] : null;
    if (scratch != null) {
      scratch[0] = other;
    }
    int[] counts = new int[1];
    counts[0] += 1;
  }

  // A conditional expression of primitive type unboxes its operands, and boxing its result might
  // yield an object that existed before the call.
  @SuppressWarnings({"deprecation", "removal"})
  @SideEffectsOnly("this")
  void conditionalOfPrimitiveType(boolean b) {
    Object value = b ? new Integer(1) : new Short((short) 1);
    // :: error: (purity.incorrect.sideeffectsonly)
    modifiesObject(value);
  }

  // A cast to a primitive type unboxes its operand, and boxing the result might yield an object
  // that existed before the call.
  @SuppressWarnings({"deprecation", "removal"})
  @SideEffectsOnly("this")
  void primitiveCast() {
    Object value = (int) new Integer(5);
    // :: error: (purity.incorrect.sideeffectsonly)
    modifiesObject(value);
  }

  @SideEffectsOnly("#1")
  void modifiesObject(Object o) {}

  @SideEffectsOnly("this")
  void loopVariableReassigned(List<List<String>> lists) {
    // Each iteration assigns the loop variable, so assigning a new object to it in the body does
    // not make it fresh.
    for (List<String> l : lists) {
      // :: error: (purity.incorrect.sideeffectsonly)
      l.add("x");
      l = new ArrayList<>();
    }
  }
}
