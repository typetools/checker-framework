// Whether the result of a method call is covered by a `@SideEffectsOnly` annotation that lists
// the call's receiver or its arguments.

import java.nio.file.WatchEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class CallResultSideEffects {

  // `List.subList` is `@SideEffectFree`, so `a.subList(0, 1)` is assumed to be part of `a` and is
  // reached through it.  Modifying it is therefore permitted by `@SideEffectsOnly("#1")`.
  @SideEffectsOnly("#1")
  void modifiesResultOfPureCall(List<String> a) {
    a.subList(0, 1).add("x");
  }

  static List<String> global = new ArrayList<>();

  // A method that is not side-effect-free may return an object that its receiver does not reach,
  // as this one returns a static field.
  @SideEffectsOnly("this")
  List<String> getGlobal() {
    return global;
  }

  // The result of a call that is not side-effect-free is not reached through the call's receiver,
  // so modifying it is not permitted by an annotation that lists only the receiver.
  @SideEffectsOnly("this")
  void modifiesResultOfImpureCall() {
    // :: error: (purity.incorrect.sideeffectsonly)
    getGlobal().add("x");
  }

  static class Box {
    Object content;
  }

  Box box = new Box();

  @Pure
  Box pick(Box b) {
    return b;
  }

  // `this.pick(b)` might return `b`, which `this` does not reach.  So modifying the result is not
  // permitted by an annotation that lists only the receiver.
  @SideEffectsOnly("this")
  void modifiesPickOfArgument(Box b) {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.pick(b).content = null;
  }

  // `this.pick(this.box)` might return its argument `this.box` or a part of `this`; `this` reaches
  // both.
  @SideEffectsOnly("this")
  void modifiesPickOfField() {
    this.pick(this.box).content = null;
  }

  Map<Box, List<Box>> adjacency = new HashMap<>();

  // `Map.get` is side-effect-free, so `this.adjacency.get(b)` might return `b` or an object that
  // `b` reaches.  So modifying the result is not permitted by an annotation that lists only `this`.
  @SideEffectsOnly("this")
  void addEdgeThis(Box b, Box c) {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.adjacency.get(b).add(c);
  }

  // `this` reaches the receiver of `this.adjacency.get(b)`, and `#1` reaches its argument.
  @SideEffectsOnly({"this", "#1"})
  void addEdge(Box b, Box c) {
    this.adjacency.get(b).add(c);
  }

  @Pure
  Box lookup(String key) {
    return box;
  }

  // A `String` reaches no mutable object, so `this.lookup(key)` returns an object that `this`
  // reaches.
  @SideEffectsOnly("this")
  void modifiesLookupOfString(String key) {
    this.lookup(key).content = null;
  }

  // A type variable whose upper bound is `String` reaches no mutable object either.
  @SideEffectsOnly("this")
  <T extends String> void modifiesLookupOfStringTypeVariable(T key) {
    this.lookup(key).content = null;
  }

  // A type variable whose upper bound is an intersection that includes `String` is `String`, so
  // it reaches no mutable object either.
  @SideEffectsOnly("this")
  <T extends String & java.io.Serializable> void modifiesLookupOfStringIntersectionTypeVariable(
      T key) {
    this.lookup(key).content = null;
  }

  @Pure
  <T> Box lookupGenericIntersection(T key) {
    return box;
  }

  // A type variable whose upper bound is an intersection of interfaces might reach a mutable
  // object.
  @SideEffectsOnly("this")
  <T extends Comparable<T> & java.io.Serializable> void modifiesLookupOfInterfaceIntersection(
      T key) {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.lookupGenericIntersection(key).content = null;
  }

  @Pure
  Box lookupByNumber(Integer key) {
    return box;
  }

  // A type variable whose upper bound is a boxed primitive type reaches no mutable object.
  @SideEffectsOnly("this")
  <T extends Integer> void modifiesLookupOfIntegerTypeVariable(T key) {
    this.lookupByNumber(key).content = null;
  }

  @Pure
  <T> Box lookupGeneric(T key) {
    return box;
  }

  // A type variable whose upper bound is `Object` might reach a mutable object, which
  // `this.lookupGeneric(key)` might return.
  @SideEffectsOnly("this")
  <T> void modifiesLookupOfObjectTypeVariable(T key) {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.lookupGeneric(key).content = null;
  }

  // The literal `null` reaches no object.
  @SideEffectsOnly("this")
  void modifiesPickOfNull() {
    this.pick(null).content = null;
  }

  // A cast of the literal `null` reaches no object either.
  @SideEffectsOnly("this")
  void modifiesPickOfCastNull() {
    this.pick((Box) null).content = null;
  }

  @Pure
  Box lookupByClass(Class<?> key) {
    return box;
  }

  // A class literal reaches no mutable object.
  @SideEffectsOnly("this")
  void modifiesLookupOfClassLiteral() {
    this.lookupByClass(CallResultSideEffects.class).content = null;
  }

  static final Box SHARED = new Box();

  enum Key {
    A;

    Box box = new Box();
  }

  @Pure
  Box lookupByKey(Key key) {
    return key.box;
  }

  // A static field might reach a mutable object, as `Key.A` reaches `Key.A.box`, which
  // `this.lookupByKey(Key.A)` returns.
  @SideEffectsOnly("this")
  void modifiesLookupOfEnumConstant() {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.lookupByKey(Key.A).content = null;
  }

  // `this.pick(SHARED)` returns `SHARED`, which `this` does not reach.
  @SideEffectsOnly("this")
  void modifiesPickOfStaticField() {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.pick(SHARED).content = null;
  }

  @Pure
  static Box first(List<Box> boxes) {
    return boxes.get(0);
  }

  // The receiver of a static method is a class name, which reaches no object, so `#1` reaches
  // everything that `first(boxes)` might return.
  @SideEffectsOnly("#1")
  void modifiesStaticCallResult(List<Box> boxes) {
    first(boxes).content = null;
  }

  @Pure
  static Box getShared() {
    return SHARED;
  }

  // A static method with no argument that might reach its result can return a static field, as
  // `getShared()` returns `SHARED`, so its result is not reached through `this`.
  @SideEffectsOnly("this")
  void modifiesStaticCallResultWithoutArguments() {
    // :: error: (purity.incorrect.sideeffectsonly)
    getShared().content = null;
  }

  @Pure
  static Box getSharedByIndex(int i) {
    return SHARED;
  }

  // An argument that reaches no mutable object does not reach the result either.
  @SideEffectsOnly("this")
  void modifiesStaticCallResultWithImmutableArgument() {
    // :: error: (purity.incorrect.sideeffectsonly)
    getSharedByIndex(0).content = null;
  }

  @Pure
  static Box getSharedByName(String name) {
    return SHARED;
  }

  // A string argument reaches no mutable object, so it does not make the result reached through
  // `this`.
  @SideEffectsOnly("this")
  void modifiesStaticCallResultOfString() {
    // :: error: (purity.incorrect.sideeffectsonly)
    getSharedByName("a").content = null;
  }

  // `first(boxes)` might return an element of `boxes`, which `this` does not reach.
  @SideEffectsOnly("this")
  void modifiesStaticCallResultOfArgument(List<Box> boxes) {
    // :: error: (purity.incorrect.sideeffectsonly)
    first(boxes).content = null;
  }

  // The call itself may be listed.
  @SideEffectsOnly("CallResultSideEffects.getShared()")
  void modifiesStaticCallResultListed() {
    getShared().content = null;
  }

  @Pure
  Box lookupAll(String... keys) {
    return box;
  }

  // The array that holds the varargs is created at the call site; its elements are strings.
  @SideEffectsOnly("this")
  void modifiesLookupAllOfStrings() {
    this.lookupAll("a", "b").content = null;
  }

  @Pure
  Box pickAny(Box... boxes) {
    return boxes[0];
  }

  // `this.pickAny(this.box)` might return the element `this.box`, which `this` reaches.
  @SideEffectsOnly("this")
  void modifiesPickAnyOfField() {
    this.pickAny(this.box).content = null;
  }

  // `this.pickAny(this.box, b)` might return the element `b`, which `this` does not reach.
  @SideEffectsOnly("this")
  void modifiesPickAnyOfArgument(Box b) {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.pickAny(this.box, b).content = null;
  }

  @Pure
  Box context(WatchEvent<Box> event) {
    return box;
  }

  // A `WatchEvent` cannot be modified, but its context can be: `this.context(event)` might return
  // the object that `event.context()` returns, which `this` does not reach.
  @SideEffectsOnly("this")
  void modifiesContextOfEvent(WatchEvent<Box> event) {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.context(event).content = null;
  }
}
