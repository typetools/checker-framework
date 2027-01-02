// A call that appears only after the compiler desugars the source code is checked just as an
// explicitly written call is:  the `iterator()`, `hasNext()`, and `next()` calls of an enhanced
// `for` loop, and the `close()` call of a try-with-resources statement.

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class DesugaredCalls {

  static List<String> log = new ArrayList<>();

  // The iterator that an enhanced `for` loop creates did not exist before the call, so no caller
  // can observe a modification of it.  `Collection.iterator()` is `@SideEffectFree`,
  // `Iterator.hasNext()` is `@Pure`, and `Iterator.next()` is `@SideEffectsOnly("this")`, whose
  // receiver is that iterator.
  @SideEffectsOnly("this")
  void enhancedForOverCollection(List<String> lst) {
    for (String s : lst) {}
  }

  // Iterating over an array involves no call at all.
  @SideEffectsOnly("this")
  void enhancedForOverArray(String[] a) {
    for (String s : a) {}
  }

  static class Registry implements Iterable<String> {
    @Override
    @SideEffectsOnly("DesugaredCalls.log")
    public Iterator<String> iterator() {
      log.add("iterated");
      return Collections.<String>emptyList().iterator();
    }
  }

  @SideEffectsOnly("this")
  void enhancedForCallsIterator(Registry r) {
    // The implicit call to `r.iterator()` modifies `DesugaredCalls.log`, which this method's
    // annotation does not list.
    // :: error: (purity.incorrect.sideeffectsonly)
    for (String s : r) {}
  }

  @SideEffectsOnly("DesugaredCalls.log")
  void enhancedForCallsIteratorPermitted(Registry r) {
    // `r.iterator()` modifies only `DesugaredCalls.log`, which this method's annotation lists.
    for (String s : r) {}
  }

  static class UnannotatedIterable implements Iterable<String> {
    @Override
    public Iterator<String> iterator() {
      return Collections.<String>emptyList().iterator();
    }
  }

  @SideEffectsOnly("this")
  void enhancedForCallsUnannotatedIterator(UnannotatedIterable u) {
    // `iterator()` has no side-effect annotation, so it might modify arbitrary state.
    // :: error: (purity.unknown.sideeffectsonly)
    for (String s : u) {}
  }

  // `StringIterator.next()` returns `String` where `Iterator<String>.next()` erases to `Object`,
  // and `CovariantRegistry.iterator()` returns `StringIterator` where `Iterable.iterator()` erases
  // to `Iterator`, so javac adds a bridge method to each class.  A bridge carries none of the
  // annotations of the method it forwards to, so the loop below would report
  // `purity.unknown.sideeffectsonly` if a member lookup returned one.  Which of the two members a
  // lookup encounters first is unspecified, so this test exercises the lookup rather than pinning
  // down its order.
  static class StringIterator implements Iterator<String> {
    @SideEffectFree
    StringIterator() {}

    @Override
    @Pure
    public boolean hasNext() {
      return false;
    }

    @Override
    @SideEffectsOnly("this")
    public String next() {
      throw new java.util.NoSuchElementException();
    }
  }

  static class CovariantRegistry implements Iterable<String> {
    @Override
    @SideEffectFree
    public StringIterator iterator() {
      return new StringIterator();
    }
  }

  @SideEffectsOnly("this")
  void enhancedForOverCovariantIterator(CovariantRegistry r) {
    for (String s : r) {}
  }

  // A type that inherits `iterator()` from two unrelated interfaces calls the one with the more
  // specific return type, `StringIterable.iterator()`, regardless of the order of the interfaces.
  // That return type, `LoggingIterator` (declared below), has a `next()` that modifies
  // `DesugaredCalls.log`, so each loop below reports `purity.incorrect.sideeffectsonly` only if the
  // check selects `StringIterable.iterator()`.  If it selected
  // `UnannotatedIterableInterface.iterator()`, the check would use `Iterator<String>.next()`, which
  // modifies only the new iterator.  Each loop also reports `purity.unknown.sideeffectsonly`,
  // because the `iterator()` that runs might be inherited from a superclass that implements only
  // `UnannotatedIterableInterface`, whose `iterator()` has no side-effect annotation.
  interface StringIterable {
    @SideEffectFree
    LoggingIterator iterator();
  }

  interface UnannotatedIterableInterface extends Iterable<String> {
    @Override
    Iterator<String> iterator();
  }

  interface StringIterableFirst extends StringIterable, UnannotatedIterableInterface {}

  interface StringIterableLast extends UnannotatedIterableInterface, StringIterable {}

  @SideEffectsOnly("this")
  void enhancedForOverStringIterableFirst(StringIterableFirst r) {
    // :: error: (purity.incorrect.sideeffectsonly) :: error: (purity.unknown.sideeffectsonly)
    for (String s : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverStringIterableLast(StringIterableLast r) {
    // :: error: (purity.incorrect.sideeffectsonly) :: error: (purity.unknown.sideeffectsonly)
    for (String s : r) {}
  }

  // The iterator of a `GenericIterable<I>` has type `I`.  The check uses the `hasNext()` and
  // `next()` methods of the type argument for `I`, not those of its bound.
  abstract static class LoggingIterator implements Iterator<String> {
    // `Iterator.next()` is `@SideEffectsOnly("this")`.
    @Override
    @SideEffectsOnly("DesugaredCalls.log")
    // :: error: (purity.sideeffectsonly.overriding)
    public abstract String next();
  }

  abstract static class NonLoggingIterator extends LoggingIterator {
    @Override
    @SideEffectFree
    public abstract String next();
  }

  abstract static class GenericIterable<I extends LoggingIterator> implements Iterable<String> {
    @Override
    @SideEffectFree
    public abstract I iterator();
  }

  @SideEffectsOnly("this")
  void enhancedForOverNonLoggingIterator(GenericIterable<NonLoggingIterator> r) {
    for (String s : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverLoggingIterator(GenericIterable<LoggingIterator> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (String s : r) {}
  }

  // `next()` of a `Both` resolves to `StringNext.next()`, whose return type is more specific than
  // that of `Iterator<Object>.next()`.  `StringNext.next()` has no side-effect annotation.  The
  // method that runs also overrides `Iterator.next()`, but `Iterator.next()`'s contract does not
  // suffice:  in `class Impl extends Base implements Both`, the method that runs might be a
  // `Base.next()` in a class `Base implements StringNext`, and no override check relates
  // `Base.next()` to `Iterator.next()`.
  interface StringNext {
    String next();
  }

  interface Both extends Iterator<Object>, StringNext {}

  abstract static class Source<I extends Iterator<Object>> implements Iterable<Object> {
    @Override
    @SideEffectFree
    public abstract I iterator();
  }

  @SideEffectsOnly("this")
  void enhancedForOverUnannotatedMoreSpecificNext(Source<Both> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // `next()` of an `InheritsNext` resolves to the concrete `NextBase.next()`, which runs.  It has
  // no side-effect annotation, and no override check relates it to `Iterator.next()`, so its
  // contract is unknown.
  abstract static class NextBase {
    public Object next() {
      return new Object();
    }
  }

  abstract static class InheritsNext extends NextBase implements Iterator<Object> {}

  @SideEffectsOnly("this")
  void enhancedForOverInheritedUnannotatedNext(Source<InheritsNext> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // The same, but the bound of the iterator's type parameter declares a `next()` whose contract is
  // more specific than `Iterator.next()`'s.  The method that runs overrides `LoggingObjectNext`'s,
  // so the check uses that contract rather than `Iterator.next()`'s.  As for a `Both`, the
  // unannotated `StringNext.next()` might also be the only declaration that an override check
  // relates to the method that runs.
  interface LoggingObjectNext extends Iterator<Object> {
    @Override
    @SideEffectsOnly("DesugaredCalls.log")
    // :: error: (purity.sideeffectsonly.overriding)
    Object next();
  }

  interface LoggingBoth extends LoggingObjectNext, StringNext {}

  abstract static class LoggingSource<I extends LoggingObjectNext> implements Iterable<Object> {
    @Override
    @SideEffectFree
    public abstract I iterator();
  }

  @SideEffectsOnly("this")
  void enhancedForOverUnannotatedMoreSpecificLoggingNext(LoggingSource<LoggingBoth> r) {
    // :: error: (purity.incorrect.sideeffectsonly) :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // The same, but the bound of the iterator's type parameter is `Iterator<Object>`.  The
  // substituted iterator type, `LoggingBoth`, still reveals the contract of
  // `LoggingObjectNext.next()`.
  @SideEffectsOnly("this")
  void enhancedForOverUnannotatedMoreSpecificLoggingNextOfPlainBound(Source<LoggingBoth> r) {
    // :: error: (purity.incorrect.sideeffectsonly) :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // `BackedBoth` inherits `BackedIterator.next()` and the unrelated `NarrowNext.next()`.
  // Resolution chooses `NarrowNext.next()` for its more specific return type, but the method that
  // runs also overrides `BackedIterator.next()`, whose contract reveals a modification of
  // `this.backing`, which might be an object that existed before the loop.
  abstract static class BackedIterator implements Iterator<Object> {
    List<Object> backing;

    @Override
    @SideEffectsOnly("this.backing")
    public abstract Object next();
  }

  interface NarrowNext {
    @SideEffectsOnly("this")
    String next();
  }

  abstract static class BackedBoth extends BackedIterator implements NarrowNext {}

  abstract static class BackedSource<I extends BackedIterator> implements Iterable<Object> {
    @Override
    @SideEffectFree
    public abstract I iterator();
  }

  @SideEffectsOnly("this")
  void enhancedForOverBackedBoth(BackedSource<BackedBoth> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // `next()` of an `OwnBackedStringBoth` resolves to the unannotated `StringNext.next()`, whose
  // return type is the most specific.  The method that runs also overrides `OwnNext.next()` and
  // `BackedNext.next()`, so it obeys both of their contracts.  `OwnNext.next()` modifies only the
  // new iterator, but `BackedNext.next()` reveals a modification of `this.backing()`, which might
  // be an object that existed before the loop.  The check must not stop at the first contract.
  interface OwnNext {
    @SideEffectsOnly("this")
    Object next();
  }

  interface BackedNext {
    @Pure
    List<Object> backing();

    @SideEffectsOnly("this.backing()")
    Object next();
  }

  interface OwnBackedStringBoth extends Iterator<Object>, OwnNext, BackedNext, StringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverOwnBackedStringBoth(Source<OwnBackedStringBoth> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // `MergedIterable` inherits `SideEffectFreeIterableBase.iterator()` and the unrelated
  // `PlainIterable.iterator()`, which have the same return type.  Whichever one resolution chooses,
  // the method that runs overrides both, so it obeys the `@SideEffectFree` contract.
  abstract static class SideEffectFreeIterableBase implements Iterable<String> {
    @Override
    @SideEffectFree
    public abstract Iterator<String> iterator();
  }

  interface PlainIterable {
    Iterator<String> iterator();
  }

  abstract static class MergedIterable extends SideEffectFreeIterableBase
      implements PlainIterable {}

  @SideEffectsOnly("this")
  void enhancedForOverMergedIterable(MergedIterable r) {
    for (String s : r) {}
  }

  // `TokenIterator.next()` is permitted to modify the value of `this.token()`, where `this` is the
  // new iterator.  That value is a `String`, which is immutable, so the call modifies nothing.
  interface TokenIterator extends Iterator<Object> {
    @Pure
    String token();

    @Override
    @SideEffectsOnly("this.token()")
    Object next();
  }

  @SideEffectsOnly("this")
  void enhancedForOverTokenIterator(Source<TokenIterator> r) {
    for (Object o : r) {}
  }

  // The same, but `next()` is permitted to modify a mutable value, which might have existed before
  // the loop.
  interface BufferIterator extends Iterator<Object> {
    @Pure
    List<Object> buffer();

    @Override
    @SideEffectsOnly("this.buffer()")
    Object next();
  }

  @SideEffectsOnly("this")
  void enhancedForOverBufferIterator(Source<BufferIterator> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // The type argument of the iterator's type determines whether the value of `this.token()` is
  // mutable.
  interface GenericTokenIterator<T> extends Iterator<Object> {
    @Pure
    T token();

    @Override
    @SideEffectsOnly("this.token()")
    Object next();
  }

  @SideEffectsOnly("this")
  void enhancedForOverImmutableGenericTokenIterator(Source<GenericTokenIterator<String>> r) {
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverWildcardGenericTokenIterator(
      Source<? extends GenericTokenIterator<? extends String>> r) {
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverMutableGenericTokenIterator(Source<GenericTokenIterator<List<Object>>> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // `TokenOuter.this` is the enclosing instance, not the receiver.  If the enclosing instance is a
  // `TokenOuter<List<Object>>`, then the type of `TokenOuter.this.token()` is `List<Object>`, which
  // is mutable, even though the type of `this.token()` is `String`.
  abstract static class TokenOuter<T> {
    @Pure
    abstract T token();

    abstract class EnclosingTokenIterator extends TokenOuter<String> implements Iterator<Object> {
      @Override
      @SideEffectsOnly("TokenOuter.this.token()")
      public abstract Object next();
    }

    abstract class EnclosingTokenCloseable extends TokenOuter<String> implements AutoCloseable {
      @Override
      @SideEffectsOnly("TokenOuter.this.token()")
      public abstract void close();
    }
  }

  @SideEffectsOnly("this")
  void enhancedForOverEnclosingTokenIterator(
      Source<TokenOuter<List<Object>>.EnclosingTokenIterator> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void tryWithResourcesOnEnclosingTokenCloseable(
      TokenOuter<List<Object>>.EnclosingTokenCloseable c) {
    // :: error: (purity.incorrect.sideeffectsonly)
    try (c) {}
  }

  // The same as `GenericTokenIterator`, for a final field.
  abstract static class FinalFieldIterator<T> implements Iterator<Object> {
    final T token;

    FinalFieldIterator(T token) {
      this.token = token;
    }

    @Override
    @SideEffectsOnly("this.token")
    public abstract Object next();
  }

  @SideEffectsOnly("this")
  void enhancedForOverImmutableFinalFieldIterator(Source<FinalFieldIterator<String>> r) {
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverMutableFinalFieldIterator(Source<FinalFieldIterator<List<Object>>> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // A call cannot modify the value of a final field whose type is immutable, but it can modify the
  // value of a final field whose type is mutable, and it can assign a non-final field.
  static final String FINAL_TOKEN = "token";

  static final List<String> FINAL_LIST = new ArrayList<>();

  static String nonFinalToken = "token";

  interface FinalTokenIterator extends Iterator<Object> {
    @Override
    @SideEffectsOnly("DesugaredCalls.FINAL_TOKEN")
    // :: error: (purity.sideeffectsonly.overriding)
    Object next();
  }

  interface FinalListIterator extends Iterator<Object> {
    @Override
    @SideEffectsOnly("DesugaredCalls.FINAL_LIST")
    // :: error: (purity.sideeffectsonly.overriding)
    Object next();
  }

  interface NonFinalTokenIterator extends Iterator<Object> {
    @Override
    @SideEffectsOnly("DesugaredCalls.nonFinalToken")
    // :: error: (purity.sideeffectsonly.overriding)
    Object next();
  }

  @SideEffectsOnly("this")
  void enhancedForOverFinalTokenIterator(Source<FinalTokenIterator> r) {
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverFinalListIterator(Source<FinalListIterator> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverNonFinalTokenIterator(Source<NonFinalTokenIterator> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // A class declares the `next()` whose contract permits modifying only an immutable value.  The
  // method that runs obeys that contract, so the contract of `BufferNext.next()` does not matter.
  abstract static class TokenIteratorBase implements Iterator<Object> {
    @Pure
    abstract String token();

    @Override
    @SideEffectsOnly("this.token()")
    public abstract Object next();
  }

  interface BufferNext {
    @Pure
    List<Object> buffer();

    @SideEffectsOnly("this.buffer()")
    Object next();
  }

  abstract static class TokenAndBufferIterator extends TokenIteratorBase implements BufferNext {}

  @SideEffectsOnly("this")
  void enhancedForOverTokenAndBufferIterator(Source<TokenAndBufferIterator> r) {
    for (Object o : r) {}
  }

  // The iterator of a raw `IntersectionIterable` has the erased type `Iterator`, but it is still an
  // `I`, so the check uses `LoggingNext.next()`, which `I` inherits, not `Iterator.next()`.
  interface LoggingNext extends Iterator<String> {
    @Override
    @SideEffectsOnly("DesugaredCalls.log")
    // :: error: (purity.sideeffectsonly.overriding)
    String next();
  }

  abstract static class IntersectionIterable<I extends Iterator<String> & LoggingNext>
      implements Iterable<String> {
    @Override
    @SideEffectFree
    public abstract I iterator();
  }

  @SideEffectsOnly("this")
  void enhancedForOverRawIntersectionIterable(IntersectionIterable r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // The same, for a multi-catch parameter whose alternatives share a superclass that implements a
  // raw generic interface.  The members of a union type are those of its least upper bound, which
  // is raw here, so the check uses `LoggingNext.next()`.
  interface IntersectionIterableInterface<I extends Iterator<String> & LoggingNext>
      extends Iterable<String> {
    @Override
    @SideEffectFree
    I iterator();
  }

  @SuppressWarnings("serial")
  abstract static class RawIterableException extends Exception
      implements IntersectionIterableInterface {}

  @SuppressWarnings("serial")
  abstract static class RawIterableExceptionA extends RawIterableException {}

  @SuppressWarnings("serial")
  abstract static class RawIterableExceptionB extends RawIterableException {}

  @SideEffectFree
  void throwsRawIterableExceptions() throws RawIterableExceptionA, RawIterableExceptionB {}

  @SideEffectsOnly("this")
  void enhancedForOverRawMultiCatch() {
    try {
      throwsRawIterableExceptions();
    } catch (RawIterableExceptionA | RawIterableExceptionB e) {
      // :: error: (purity.incorrect.sideeffectsonly)
      for (Object o : e) {}
    }
  }

  // A class that inherits an abstract `iterator()` from its superclass and a default `iterator()`
  // from an interface.  Resolution chooses the superclass's method, whose return type is more
  // specific, so the check uses `LoggingIterator.next()`.
  abstract static class AbstractLoggingIterable {
    @SideEffectFree
    public abstract LoggingIterator iterator();
  }

  interface DefaultIterable extends Iterable<String> {
    @Override
    @SideEffectFree
    default Iterator<String> iterator() {
      return null;
    }
  }

  abstract static class AbstractAndDefault extends AbstractLoggingIterable
      implements DefaultIterable {}

  @SideEffectsOnly("this")
  void enhancedForOverAbstractAndDefault(AbstractAndDefault r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (String s : r) {}
  }

  // `next()` of a `QuietAndLoggingBoth` resolves to `LoggingStringNext.next()`, whose return type
  // is more specific than that of `QuietNext.next()`.  The check uses the contract of
  // `LoggingStringNext.next()`, as for an explicit call `it.next()`.  The `@SideEffectFree`
  // contract of `QuietNext.next()` does not suffice:  in `class Impl extends Base implements
  // QuietAndLoggingBoth`, the method that runs might be a `Base.next()` that modifies state, and no
  // override check relates `Base.next()` to `QuietNext.next()`.
  interface QuietNext {
    @SideEffectFree
    Object next();
  }

  interface LoggingStringNext {
    @SideEffectsOnly("DesugaredCalls.log")
    String next();
  }

  interface QuietAndLoggingBoth extends Iterator<Object>, QuietNext, LoggingStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverQuietSiblingNext(Source<QuietAndLoggingBoth> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // The same, without `QuietNext`:  the method that runs might modify `DesugaredCalls.log`.
  interface LoggingOnlyBoth extends Iterator<Object>, LoggingStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverLoggingSiblingNext(Source<LoggingOnlyBoth> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // `next()` of a `BlockedDefaultNext` resolves to the default `LoggingDefaultNext.next()`, whose
  // return type is more specific than that of `PureNextBase.next()`.  But the default method never
  // runs:  every concrete subclass must implement the abstract `PureNextBase.next()`, and that
  // implementation overrides the default method and modifies nothing.
  abstract static class PureNextBase {
    @SideEffectFree
    public abstract Object next();
  }

  interface LoggingDefaultNext {
    @SideEffectsOnly("DesugaredCalls.log")
    default String next() {
      log.add("next");
      return "";
    }
  }

  abstract static class BlockedDefaultNext extends PureNextBase
      implements Iterator<Object>, LoggingDefaultNext {}

  @SideEffectsOnly("this")
  void enhancedForOverBlockedDefaultNext(Source<BlockedDefaultNext> r) {
    for (Object o : r) {}
  }

  // The same, but the abstract `next()` modifies only the iterator.  The blocked default method's
  // contract, which permits a modification of `DesugaredCalls.log`, still does not count.
  abstract static class ReceiverOnlyNextBase {
    @SideEffectsOnly("this")
    public abstract Object next();
  }

  abstract static class BlockedDefaultReceiverOnlyNext extends ReceiverOnlyNextBase
      implements Iterator<Object>, LoggingDefaultNext {}

  @SideEffectsOnly("this")
  void enhancedForOverBlockedDefaultReceiverOnlyNext(Source<BlockedDefaultReceiverOnlyNext> r) {
    for (Object o : r) {}
  }

  static class Resource implements AutoCloseable {
    @SideEffectsOnly("this")
    Resource() {}

    @Override
    @SideEffectsOnly("DesugaredCalls.log")
    public void close() {
      log.add("closed");
    }
  }

  @SideEffectsOnly("this")
  void tryWithResourcesCallsClose() {
    // The implicit call to `r.close()` modifies `DesugaredCalls.log`.
    // :: error: (purity.incorrect.sideeffectsonly)
    try (Resource r = new Resource()) {}
  }

  @SideEffectsOnly("DesugaredCalls.log")
  void tryWithResourcesCallsClosePermitted() {
    try (Resource r = new Resource()) {}
  }

  // A try-with-resources statement does not call `close()` on a null resource.
  @SideEffectsOnly("this")
  void tryWithNullResource() {
    try (Resource r = null) {}
  }

  static class SelfClosingResource implements AutoCloseable {
    boolean closed;

    @SideEffectsOnly("this")
    SelfClosingResource() {}

    @Override
    @SideEffectsOnly("this")
    public void close() {
      closed = true;
    }
  }

  // The resource is an object that this method created, so closing it is not visible to the
  // caller.
  @SideEffectsOnly("this")
  void tryWithResourcesOnFreshResource() {
    try (SelfClosingResource r = new SelfClosingResource()) {}
  }

  // As for `MergedIterable`, the method that runs overrides both `close()` methods, so it obeys the
  // `@SideEffectFree` contract.
  abstract static class SideEffectFreeCloseableBase implements AutoCloseable {
    @Override
    @SideEffectFree
    public abstract void close();
  }

  interface PlainCloseable {
    void close();
  }

  abstract static class MergedCloseable extends SideEffectFreeCloseableBase
      implements PlainCloseable {}

  @SideEffectsOnly("this")
  void tryWithResourcesOnMergedCloseable(MergedCloseable c) {
    try (MergedCloseable r = c) {}
  }

  // The method that runs overrides both `close()` methods, so it modifies only `this.f`, which the
  // caller's annotation covers, even though it does not cover `this`.
  abstract static class FieldCloseableBase implements AutoCloseable {
    List<String> f;

    @Override
    @SideEffectsOnly("this.f")
    public abstract void close();
  }

  interface ThisCloseable {
    @SideEffectsOnly("this")
    void close();
  }

  abstract static class MergedFieldCloseable extends FieldCloseableBase implements ThisCloseable {}

  @SideEffectsOnly("#1.f")
  void tryWithResourcesOnMergedFieldCloseable(MergedFieldCloseable c) {
    try (c) {}
  }

  @SideEffectsOnly("this")
  void tryWithResourcesOnMergedFieldCloseableNotPermitted(MergedFieldCloseable c) {
    // :: error: (purity.incorrect.sideeffectsonly)
    try (c) {}
  }

  // A static getter's receiver and arguments are unmodifiable, but the object that it returns
  // might be mutable.  So, the contract of `GetterCloseableBase.close()` is not covered by the
  // caller's annotation, and the contract of `LogCloseable.close()` is checked too.
  @Pure
  static List<String> getLog() {
    return log;
  }

  abstract static class GetterCloseableBase implements AutoCloseable {
    @Override
    @SideEffectsOnly("DesugaredCalls.getLog()")
    public abstract void close();
  }

  interface LogCloseable {
    @SideEffectsOnly("DesugaredCalls.log")
    void close();
  }

  abstract static class MergedGetterCloseable extends GetterCloseableBase implements LogCloseable {}

  @SideEffectsOnly("this")
  void tryWithResourcesOnMergedGetterCloseable(MergedGetterCloseable c) {
    // :: error: (purity.incorrect.sideeffectsonly)
    try (c) {}
  }

  // The method that runs might be `WorkCloseBase.close()`, which an implementation of
  // `QuietCloseable` can inherit without overriding it.  So the `@SideEffectFree` contract of
  // `QuietCloseable.close()` does not constrain it, and the call might modify arbitrary state.
  abstract static class UnannotatedCloseBase implements AutoCloseable {
    @Override
    public abstract void close();
  }

  interface QuietCloseable {
    @SideEffectFree
    void close();
  }

  static class WorkCloseBase extends UnannotatedCloseBase {
    @Override
    public void close() {
      log.add("closed");
    }
  }

  static class InheritsWorkClose extends WorkCloseBase implements QuietCloseable {}

  @SideEffectsOnly("this")
  <T extends UnannotatedCloseBase & QuietCloseable> void tryWithResourcesOnClassAndInterfaceClose(
      T c) {
    // :: error: (purity.unknown.sideeffectsonly)
    try (c) {}
  }

  // The only contract names the getter, so the `purity.incorrect.sideeffectsonly` error comes from
  // the getter's result itself, not from a sibling contract that names `DesugaredCalls.log`.  The
  // `purity.unknown.sideeffectsonly` error comes from `UnannotatedCloseableBase.close()`, which has
  // no contract, as in `tryWithResourcesOnClassAndInterfaceClose`.
  abstract static class UnannotatedCloseableBase implements AutoCloseable {
    @Override
    public abstract void close();
  }

  interface GetterCloseable extends AutoCloseable {
    @Override
    @SideEffectsOnly("DesugaredCalls.getLog()")
    void close();
  }

  abstract static class MergedUnannotatedGetterCloseable extends UnannotatedCloseableBase
      implements GetterCloseable {}

  @SideEffectsOnly("this")
  void tryWithResourcesOnMergedUnannotatedGetterCloseable(MergedUnannotatedGetterCloseable c) {
    // :: error: (purity.incorrect.sideeffectsonly) :: error: (purity.unknown.sideeffectsonly)
    try (c) {}
  }

  @SideEffectsOnly("this")
  void tryWithResourcesOnGetterCloseable(GetterCloseable c) throws Exception {
    // :: error: (purity.incorrect.sideeffectsonly)
    try (c) {}
  }

  @SideEffectsOnly("DesugaredCalls.getLog()")
  void tryWithResourcesOnGetterCloseablePermitted(GetterCloseable c) throws Exception {
    try (c) {}
  }

  // The bound of a type variable determines whether a getter's result can be modified.
  @Pure
  static <T extends String> T getImmutableBounded() {
    throw new Error("not called");
  }

  @Pure
  static <T extends Object> T getMutableBounded() {
    throw new Error("not called");
  }

  interface ImmutableBoundedGetterCloseable extends AutoCloseable {
    @Override
    @SideEffectsOnly("DesugaredCalls.getImmutableBounded()")
    void close();
  }

  interface MutableBoundedGetterCloseable extends AutoCloseable {
    @Override
    @SideEffectsOnly("DesugaredCalls.getMutableBounded()")
    void close();
  }

  @SideEffectsOnly("this")
  void tryWithResourcesOnImmutableBoundedGetterCloseable(ImmutableBoundedGetterCloseable c) {
    try (c) {}
  }

  @SideEffectsOnly("this")
  void tryWithResourcesOnMutableBoundedGetterCloseable(MutableBoundedGetterCloseable c) {
    // :: error: (purity.incorrect.sideeffectsonly)
    try (c) {}
  }

  // The type argument of the resource's type determines whether the getter's result is mutable.
  interface GenericGetterCloseable<T> extends AutoCloseable {
    @Pure
    T token();

    @Override
    @SideEffectsOnly("this.token()")
    void close();
  }

  @SideEffectsOnly("this")
  void tryWithResourcesOnImmutableGenericGetterCloseable(GenericGetterCloseable<String> c) {
    try (c) {}
  }

  @SideEffectsOnly("this")
  void tryWithResourcesOnMutableGenericGetterCloseable(GenericGetterCloseable<List<Object>> c) {
    // :: error: (purity.incorrect.sideeffectsonly)
    try (c) {}
  }

  @SideEffectsOnly("this")
  void tryWithResourcesOnUnannotatedClose(Reader reader) throws IOException {
    // `Reader.close()` has no side-effect annotation, so it might modify arbitrary state.
    // :: error: (purity.unknown.sideeffectsonly)
    try (Reader r = reader) {}
  }
}
