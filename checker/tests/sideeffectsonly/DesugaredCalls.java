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
  // So the iterator is a `LoggingIterator`, whose `next()` modifies `DesugaredCalls.log`.  If the
  // check instead used the iterator type `Iterator<String>`, whose `next()` modifies only the
  // iterator, then it would report no error.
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
    // :: error: (purity.incorrect.sideeffectsonly)
    for (String s : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverStringIterableLast(StringIterableLast r) {
    // :: error: (purity.incorrect.sideeffectsonly)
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
  // that of `Iterator<Object>.next()`.  `StringNext.next()` has no side-effect annotation, but the
  // method that runs also overrides `Iterator.next()`, so it obeys `Iterator.next()`'s contract.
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
    for (Object o : r) {}
  }

  // `next()` of a `LoggingAndStringNext` resolves to `StringNext.next()`, which has no side-effect
  // annotation.  The method that runs also overrides `LoggingObjectNext.next()`, so it obeys that
  // method's contract, which reveals more than `Iterator.next()`'s does.
  interface LoggingObjectNext extends Iterator<Object> {
    @Override
    @SideEffectsOnly("DesugaredCalls.log")
    // :: error: (purity.sideeffectsonly.overriding)
    Object next();
  }

  interface LoggingAndStringNext extends LoggingObjectNext, StringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverLoggingAndUnannotatedMoreSpecificNext(Source<LoggingAndStringNext> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // Likewise, if the `next()` that resolution chooses has a contract, the contract of another
  // supertype's `next()` still applies.  The method that runs obeys both contracts, so it has only
  // the side effects that both permit.  `ThisStringNext.next()` permits modifying only the
  // iterator, which no caller can observe, so the call has no visible side effect.
  interface ThisStringNext {
    @SideEffectsOnly("this")
    String next();
  }

  interface LoggingAndThisStringNext extends LoggingObjectNext, ThisStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverLoggingAndAnnotatedMoreSpecificNext(Source<LoggingAndThisStringNext> r) {
    for (Object o : r) {}
  }

  // The same holds if a subinterface redeclares `next()` without an annotation:  the redeclared
  // method inherits what both contracts permit, which is nothing visible.
  interface RedeclaredLoggingAndThisStringNext extends LoggingObjectNext, ThisStringNext {
    @Override
    String next();
  }

  @SideEffectsOnly("this")
  void enhancedForOverRedeclaredNext(Source<RedeclaredLoggingAndThisStringNext> r) {
    for (Object o : r) {}
  }

  // Likewise, a `@SideEffectFree` contract permits no side effect at all.
  interface SideEffectFreeStringNext {
    @SideEffectFree
    String next();
  }

  interface LoggingAndSideEffectFreeStringNext
      extends LoggingObjectNext, SideEffectFreeStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverLoggingAndSideEffectFreeNext(Source<LoggingAndSideEffectFreeStringNext> r) {
    for (Object o : r) {}
  }

  // If both contracts permit modifying `DesugaredCalls.log`, then the call might modify it.
  interface LoggingStringNext {
    @SideEffectsOnly("DesugaredCalls.log")
    String next();
  }

  interface LoggingAndLoggingStringNext extends LoggingObjectNext, LoggingStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverLoggingAndLoggingNext(Source<LoggingAndLoggingStringNext> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // `next()` of a `ThisAndLoggingStringNext` resolves to `LoggingStringNext.next()`, for its more
  // specific return type.  The method that runs also overrides `ThisObjectNext.next()`, which
  // permits modifying only the iterator, so the call has no visible side effect, though
  // `LoggingStringNext.next()` permits modifying `DesugaredCalls.log`.
  interface ThisObjectNext extends Iterator<Object> {
    @Override
    @SideEffectsOnly("this")
    Object next();
  }

  interface ThisAndLoggingStringNext extends ThisObjectNext, LoggingStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverThisAndLoggingMoreSpecificNext(Source<ThisAndLoggingStringNext> r) {
    for (Object o : r) {}
  }

  // The bound of the iterator's type parameter declares a `next()` whose contract is more specific
  // than `Iterator.next()`'s, and resolution chooses the unannotated `StringNext.next()`.  The
  // method that runs overrides `LoggingObjectNext`'s, so the check uses that contract rather than
  // `Iterator.next()`'s.
  interface LoggingBoth extends LoggingObjectNext, StringNext {}

  abstract static class LoggingSource<I extends LoggingObjectNext> implements Iterable<Object> {
    @Override
    @SideEffectFree
    public abstract I iterator();
  }

  @SideEffectsOnly("this")
  void enhancedForOverUnannotatedMoreSpecificLoggingNext(LoggingSource<LoggingBoth> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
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

  // The method that runs obeys both `iterator()` contracts.  One permits modifying only
  // `DesugaredCalls.log` and the other only `DesugaredCalls.holder`, so the call modifies neither.
  interface LoggingIterable extends Iterable<String> {
    @Override
    @SideEffectsOnly("DesugaredCalls.log")
    Iterator<String> iterator();
  }

  interface HolderIterable {
    @SideEffectsOnly("DesugaredCalls.holder")
    Iterator<String> iterator();
  }

  interface LoggingAndHolderIterable extends LoggingIterable, HolderIterable {}

  @SideEffectsOnly("this")
  void enhancedForOverLoggingAndHolderIterable(LoggingAndHolderIterable r) {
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

  // A raw type does not guarantee the type arguments that erasure discards.  A class that
  // implements
  // the raw type `TokenIterable` may return a `GenericTokenIterator<List<Object>>`, so the value of
  // `this.token()` might be mutable.
  interface TokenIterable<I extends GenericTokenIterator<String>> extends Iterable<Object> {
    @Override
    @SideEffectFree
    I iterator();
  }

  @SideEffectsOnly("this")
  <I extends GenericTokenIterator<String>> void enhancedForOverTokenIterable(TokenIterable<I> r) {
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverRawTokenIterable(TokenIterable r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // The type arguments are guaranteed if a supertype that is not raw guarantees them.
  interface StringTokenSource {
    @SideEffectFree
    GenericTokenIterator<String> iterator();
  }

  @SuppressWarnings("rawtypes")
  interface RawAndStringTokenIterable extends TokenIterable, StringTokenSource {}

  @SuppressWarnings("rawtypes")
  interface StringAndRawTokenIterable extends StringTokenSource, TokenIterable {}

  @SideEffectsOnly("this")
  void enhancedForOverRawAndStringTokenIterable(RawAndStringTokenIterable r) {
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverStringAndRawTokenIterable(StringAndRawTokenIterable r) {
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

  // The iterator of a raw `IntersectionIterable` has the erased type `Iterator`, but it is probably
  // an `I`, so the check uses `LoggingNext.next()`, which `I` inherits, not just `Iterator.next()`.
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

  // Resolution chooses `UnannotatedIterableInterface.iterator()`, because the other `iterator()` is
  // generic.  The method that runs overrides both, so the iterator has both return types, and the
  // check uses `LoggingNext.next()`.
  interface GenericMethodIterable {
    @SideEffectFree
    <I extends Iterator<String> & LoggingNext> I iterator();
  }

  interface PlainAndGenericMethodIterable
      extends UnannotatedIterableInterface, GenericMethodIterable {}

  @SideEffectsOnly("this")
  void enhancedForOverPlainAndGenericMethodIterable(PlainAndGenericMethodIterable r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (String s : r) {}
  }

  @SideEffectsOnly("DesugaredCalls.log")
  void enhancedForOverPlainAndGenericMethodIterablePermitted(PlainAndGenericMethodIterable r) {
    for (String s : r) {}
  }

  // The same, but the `iterator()` that resolution does not choose is a member of a raw type.
  interface TypeParameterIterable<I extends Iterator<String> & LoggingNext> {
    @SideEffectFree
    I iterator();
  }

  @SuppressWarnings("rawtypes")
  interface PlainAndRawIterable extends UnannotatedIterableInterface, TypeParameterIterable {}

  @SideEffectsOnly("this")
  void enhancedForOverPlainAndRawIterable(PlainAndRawIterable r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (String s : r) {}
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

  // `MixedIterable` inherits a generic and a non-generic `iterator()`, in the opposite order from
  // `PlainAndGenericMethodIterable`.  Resolution chooses the non-generic one, whose return type is
  // `Iterator<String>`.  The iterator is also an instance of the generic one's return type, so the
  // check uses `LoggingNext.next()`.
  interface MixedIterable extends GenericMethodIterable, UnannotatedIterableInterface {}

  @SideEffectsOnly("this")
  void enhancedForOverMixedIterable(MixedIterable r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (String s : r) {}
  }

  @SideEffectsOnly("DesugaredCalls.log")
  void enhancedForOverMixedIterablePermitted(MixedIterable r) {
    for (String s : r) {}
  }

  // The same, where the `iterator()` that resolution does not choose is a member of a raw type.
  @SuppressWarnings("rawtypes")
  interface RawAndPlainIterable extends IntersectionIterableInterface, PlainIterable {}

  @SideEffectsOnly("this")
  void enhancedForOverRawAndPlainIterable(RawAndPlainIterable r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // A raw type does not guarantee the bounds that erasure discards.  A class that implements
  // `RawFreeAndBufferIterable` may return any `BufferIterator`, which need not be a
  // `SideEffectFreeObjectNext`.  Therefore, the contract of `SideEffectFreeObjectNext.next()` does
  // not hide the side effect that the contract of `BufferIterator.next()` permits.
  interface FreeIterable<I extends Iterator<Object> & SideEffectFreeObjectNext>
      extends Iterable<Object> {
    @Override
    @SideEffectFree
    I iterator();
  }

  // This does not extend `Iterable<Object>`, because a type may not inherit both that and the raw
  // `Iterable` that is a supertype of the raw `FreeIterable`.
  interface BufferIteratorSource {
    @SideEffectFree
    BufferIterator iterator();
  }

  interface BufferIterable extends BufferIteratorSource, Iterable<Object> {}

  @SuppressWarnings("rawtypes")
  interface RawFreeAndBufferIterable extends FreeIterable, BufferIteratorSource {}

  @SideEffectsOnly("this")
  void enhancedForOverBufferIterable(BufferIterable r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverRawFreeAndBufferIterable(RawFreeAndBufferIterable r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // The leftmost bound is guaranteed even for a raw type, because its erasure is the erasure of
  // `I`.  The other bound is guaranteed only if the type is not raw.
  interface LoggingAndFreeIterable<I extends LoggingObjectNext & SideEffectFreeObjectNext>
      extends Iterable<Object> {
    @Override
    @SideEffectFree
    I iterator();
  }

  @SideEffectsOnly("this")
  void enhancedForOverRawLoggingAndFreeIterable(LoggingAndFreeIterable r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  <I extends LoggingObjectNext & SideEffectFreeObjectNext>
      void enhancedForOverLoggingAndFreeIterable(LoggingAndFreeIterable<I> r) {
    for (Object o : r) {}
  }

  // `CombinedIterator` inherits `LoggingNextBase.next()`, which overrides `ThisObjectNext.next()`
  // in `CombinedIterator`, though not in `LoggingNextBase`.  The method that runs is
  // `LoggingNextBase.next()` or an override of it.  `LoggingNextBase.next()` need not obey the
  // contract of `ThisObjectNext.next()`, so the call might modify `DesugaredCalls.log`.
  static class LoggingNextBase {
    @SideEffectsOnly("DesugaredCalls.log")
    public Object next() {
      throw new java.util.NoSuchElementException();
    }

    @Pure
    public boolean hasNext() {
      return false;
    }
  }

  abstract static class CombinedIterator extends LoggingNextBase implements ThisObjectNext {}

  @SideEffectsOnly("this")
  void enhancedForOverInheritedOverride(Source<CombinedIterator> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // The same, for an iterator whose type is a type variable bounded by both `LoggingNextBase` and
  // `ThisObjectNext`.  A class whose instances have that type, such as `CombinedIterator`, inherits
  // `LoggingNextBase.next()`, which need not obey the contract of `ThisObjectNext.next()`.
  @SideEffectsOnly("this")
  <I extends LoggingNextBase & ThisObjectNext> void enhancedForOverIntersectionBound(Source<I> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // `ShadowingLoggingNext.next()` overrides `LoggingNextBase.next()`, so `LoggingNextBase.next()`
  // is not a member of a type bounded by `ShadowingLoggingNext & ThisObjectNext`, and it does not
  // override `ThisObjectNext.next()` in a class whose instances have that type.  The method that
  // runs obeys the contracts of both `ShadowingLoggingNext.next()` and `ThisObjectNext.next()`,
  // which together permit no visible side effect.
  abstract static class ShadowingLoggingNext extends LoggingNextBase {
    @Override
    @SideEffectsOnly("DesugaredCalls.log")
    public abstract Object next();
  }

  @SideEffectsOnly("this")
  <I extends ShadowingLoggingNext & ThisObjectNext> void enhancedForOverShadowedIntersectionBound(
      Source<I> r) {
    for (Object o : r) {}
  }

  // As for `CombinedIterator`, but the inherited `next()` has no side-effect annotation, so the
  // call might modify arbitrary state.
  static class UnannotatedNextBase {
    public Object next() {
      log.add("next");
      throw new java.util.NoSuchElementException();
    }

    @Pure
    public boolean hasNext() {
      return false;
    }
  }

  abstract static class UnannotatedCombinedIterator extends UnannotatedNextBase
      implements ThisObjectNext {}

  @SideEffectsOnly("this")
  void enhancedForOverInheritedUnannotatedOverride(Source<UnannotatedCombinedIterator> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // As for `ShadowingLoggingNext`, but neither the shadowed `next()` nor the one that overrides it
  // has a side-effect contract.  The method that runs obeys `ThisObjectNext.next()`'s contract.
  abstract static class ShadowingUnannotatedNext extends UnannotatedNextBase {
    @Override
    public abstract Object next();
  }

  @SideEffectsOnly("this")
  <I extends ShadowingUnannotatedNext & ThisObjectNext>
      void enhancedForOverShadowedUnannotatedIntersectionBound(Source<I> r) {
    for (Object o : r) {}
  }

  // A contract that cannot be parsed does not displace the contract of the method that it
  // overrides, which the method that runs obeys too.  That contract permits modifying only
  // `DesugaredCalls.log`.  The unparseable contract is reported at the loop whether or not the
  // enclosing method's annotation permits modifying `DesugaredCalls.log`.
  abstract static class LoggingParentIterator implements Iterator<Object> {
    @Override
    @SideEffectsOnly("DesugaredCalls.log")
    // :: error: (purity.sideeffectsonly.overriding)
    public abstract Object next();
  }

  abstract static class UnparseableChildIterator extends LoggingParentIterator {
    @Override
    @SideEffectsOnly("this.noSuchField")
    // :: error: (flowexpr.parse.error.sideeffectsonly)
    public abstract Object next();
  }

  @SideEffectsOnly("DesugaredCalls.log")
  void enhancedForOverUnparseableChild(Source<UnparseableChildIterator> r) {
    // :: error: (purity.unparseable.sideeffectsonly)
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverUnparseableChildNotPermitted(Source<UnparseableChildIterator> r) {
    // :: error: (purity.unparseable.sideeffectsonly) :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // The same, for a concrete method whose contract cannot be parsed.
  static class UnparseableConcreteChildIterator extends LoggingParentIterator {
    @Override
    @Pure
    public boolean hasNext() {
      return false;
    }

    @Override
    @SideEffectsOnly("this.noSuchField")
    // :: error: (flowexpr.parse.error.sideeffectsonly)
    public Object next() {
      throw new java.util.NoSuchElementException();
    }
  }

  @SideEffectsOnly("DesugaredCalls.log")
  void enhancedForOverUnparseableConcreteChild(Source<UnparseableConcreteChildIterator> r) {
    // :: error: (purity.unparseable.sideeffectsonly)
    for (Object o : r) {}
  }

  @SideEffectsOnly("this")
  void enhancedForOverUnparseableConcreteChildNotPermitted(
      Source<UnparseableConcreteChildIterator> r) {
    // :: error: (purity.unparseable.sideeffectsonly) :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // Two contracts that are not syntactically equal can still permit a common side effect.
  // `HolderObjectNext.next()` permits modifying `DesugaredCalls.holder` and everything reached
  // through it, and `HolderItemsStringNext.next()` permits modifying `DesugaredCalls.holder.items`.
  // Both permit modifying `DesugaredCalls.holder.items`, so the call might modify it.
  static class Holder {
    List<String> items = new ArrayList<>();
  }

  static Holder holder = new Holder();

  interface HolderObjectNext extends Iterator<Object> {
    @Override
    @SideEffectsOnly("DesugaredCalls.holder")
    // :: error: (purity.sideeffectsonly.overriding)
    Object next();
  }

  interface HolderItemsStringNext {
    @SideEffectsOnly("DesugaredCalls.holder.items")
    String next();
  }

  interface HolderAndHolderItemsNext extends HolderObjectNext, HolderItemsStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverOverlappingContracts(Source<HolderAndHolderItemsNext> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // The same, where the common side effect is reached through a call.  The contracts are
  // intersected before the side effects that the enclosing method permits are removed, so the
  // intersection retains `DesugaredCalls.State.shared().items`.
  static class State {
    static final State SHARED = new State();

    List<String> items = new ArrayList<>();

    @Pure
    static State shared() {
      return SHARED;
    }
  }

  interface SharedObjectNext extends Iterator<Object> {
    @Override
    @SideEffectsOnly("DesugaredCalls.State.shared()")
    // :: error: (purity.sideeffectsonly.overriding)
    Object next();
  }

  interface SharedItemsStringNext {
    @SideEffectsOnly("DesugaredCalls.State.shared().items")
    String next();
  }

  interface SharedAndSharedItemsNext extends SharedObjectNext, SharedItemsStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverContractsReachedThroughCall(Source<SharedAndSharedItemsNext> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // A static field denotes the same location however its class is written.  `LogSub.log` is
  // `DesugaredCalls.log`, so both contracts permit modifying `DesugaredCalls.log`.
  static class LogSub extends DesugaredCalls {}

  interface LoggingViaSubclassStringNext {
    @SideEffectsOnly("DesugaredCalls.LogSub.log")
    String next();
  }

  interface LoggingAndLoggingViaSubclassNext
      extends LoggingObjectNext, LoggingViaSubclassStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverStaticFieldWrittenTwoWays(Source<LoggingAndLoggingViaSubclassNext> r) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }

  // `@SideEffectsOnly("this")` permits modifying everything reached through `this`, so the method
  // that runs, which obeys both `BackedNext.next()`'s and `ThisObjectNext.next()`'s contracts,
  // might modify `this.backing`.  That might be an object that existed before the loop, and no
  // expression at the call site denotes it.
  abstract static class BackedNext {
    Object backing = new Object();

    @SideEffectsOnly("this.backing")
    public abstract Object next();
  }

  abstract static class BackedAndThisIterator extends BackedNext implements ThisObjectNext {}

  @SideEffectsOnly("this")
  void enhancedForOverBackedAndThisContracts(Source<BackedAndThisIterator> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // The contract of `SuperBackedNext.next()` cannot be used, because it contains a `super` call.
  // The contract of `ThisObjectNext.next()` does not show that the call has no visible side effect,
  // because it permits modifying whatever is reached through the iterator, such as the result of
  // `getBacking()`.
  static class BackingHolder {
    Object backing = new Object();

    @Pure
    Object getBacking() {
      return backing;
    }
  }

  abstract static class SuperBackedNext extends BackingHolder {
    @SideEffectsOnly("super.getBacking()")
    public abstract Object next();
  }

  abstract static class SuperBackedAndThisIterator extends SuperBackedNext
      implements ThisObjectNext {}

  @SideEffectsOnly("this")
  void enhancedForOverSuperBackedAndThisContracts(Source<SuperBackedAndThisIterator> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // An instance of an intersection type has one implementation of `box()`, so `this.box().items`
  // denotes the same object in the contracts of `BoxObjectNext.next()` and `BoxStringNext.next()`.
  interface BoxObjectNext extends Iterator<Object> {
    @Pure
    Holder box();

    @Override
    @SideEffectsOnly("this.box().items")
    Object next();
  }

  interface BoxStringNext {
    @Pure
    Holder box();

    @SideEffectsOnly("this.box().items")
    String next();
  }

  @SideEffectsOnly("this")
  <I extends BoxObjectNext & BoxStringNext> void enhancedForOverIntersectionBoundWithBox(
      Source<I> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // `wideBox()` returns a `WideBox` in one contract and a `NarrowBox` in the other, so
  // `this.wideBox().holder()` names `WideBox.holder` in one and `NarrowBox.holder` in the other.
  // The one implementation of `wideBox()` returns a `NarrowBox`, so both denote the same object.
  interface WideBox {
    @Pure
    Holder holder();
  }

  interface NarrowBox extends WideBox {
    @Override
    @Pure
    Holder holder();
  }

  interface WideBoxObjectNext extends Iterator<Object> {
    @Pure
    WideBox wideBox();

    @Override
    @SideEffectsOnly("this.wideBox().holder()")
    Object next();
  }

  interface NarrowBoxStringNext {
    @Pure
    NarrowBox wideBox();

    @SideEffectsOnly("this.wideBox().holder()")
    String next();
  }

  interface CovariantBoxNext extends WideBoxObjectNext, NarrowBoxStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverCovariantNestedCalls(Source<CovariantBoxNext> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // The same, but the two return types differ only in their type arguments.  `boxCell()` returns a
  // raw `Cell` in one contract, so `this.boxCell().value()` is a `WideBox`.  It returns a
  // `Cell<NarrowBox>` in the other, as the one implementation of `boxCell()` does.
  interface Cell<T extends WideBox> {
    @Pure
    T value();
  }

  interface RawCellObjectNext extends Iterator<Object> {
    @Pure
    @SuppressWarnings("rawtypes")
    Cell boxCell();

    @Override
    @SideEffectsOnly("this.boxCell().value().holder()")
    Object next();
  }

  interface NarrowCellStringNext {
    @Pure
    Cell<NarrowBox> boxCell();

    @SideEffectsOnly("this.boxCell().value().holder()")
    String next();
  }

  interface RawAndNarrowCellNext extends RawCellObjectNext, NarrowCellStringNext {}

  @SideEffectsOnly("this")
  void enhancedForOverRawAndParameterizedNestedCalls(Source<RawAndNarrowCellNext> r) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : r) {}
  }

  // A contract that can be parsed but cannot be used causes no error if another contract shows that
  // the call has no visible side effect.  `BackedNext.next()`'s contract cannot be adapted to the
  // iterator, but the method that runs also obeys `SideEffectFreeObjectNext.next()`'s contract,
  // which permits no side effect at all.
  interface SideEffectFreeObjectNext extends Iterator<Object> {
    @Override
    @SideEffectFree
    Object next();
  }

  abstract static class BackedAndSideEffectFreeIterator extends BackedNext
      implements SideEffectFreeObjectNext {}

  @SideEffectsOnly("this")
  void enhancedForOverBackedAndSideEffectFreeContracts(Source<BackedAndSideEffectFreeIterator> r) {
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

  // As for `LoggingAndHolderIterable`, the method that runs obeys both `close()` contracts, which
  // together permit no side effect.
  interface LoggingCloseable extends AutoCloseable {
    @Override
    @SideEffectsOnly("DesugaredCalls.log")
    void close();
  }

  interface HolderCloseable {
    @SideEffectsOnly("DesugaredCalls.holder")
    void close();
  }

  interface LoggingAndHolderCloseable extends LoggingCloseable, HolderCloseable {}

  @SideEffectsOnly("this")
  void tryWithResourcesOnLoggingAndHolderCloseable(LoggingAndHolderCloseable c) {
    try (LoggingAndHolderCloseable r = c) {}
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

  // Contracts are compared after they are adapted to the receiver.  When the receiver is
  // `FieldOwner.RESOURCE`, both contracts permit modifying `FieldOwner.RESOURCE.f`.
  interface OwnerFieldCloseable {
    @SideEffectsOnly("DesugaredCalls.FieldOwner.RESOURCE.f")
    void close();
  }

  abstract static class MergedOwnerFieldCloseable extends FieldCloseableBase
      implements OwnerFieldCloseable {}

  static class FieldOwner {
    static final MergedOwnerFieldCloseable RESOURCE = makeResource();

    static MergedOwnerFieldCloseable makeResource() {
      throw new Error("not called");
    }
  }

  @SideEffectsOnly("this")
  void tryWithResourcesOnNamedReceiver() {
    // :: error: (purity.incorrect.sideeffectsonly)
    try (FieldOwner.RESOURCE) {}
  }

  @SideEffectsOnly("DesugaredCalls.FieldOwner.RESOURCE.f")
  void tryWithResourcesOnNamedReceiverPermitted() {
    try (FieldOwner.RESOURCE) {}
  }

  // One contract permits modifying only `DesugaredCalls.getLog()` and the other permits modifying
  // only `DesugaredCalls.log`.  The check compares expressions, and it does not examine the
  // getter's body, so it does not discover that the two are aliased.  Their intersection is empty.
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
    try (c) {}
  }

  // The only contract names the getter.  A static getter's receiver and arguments are unmodifiable,
  // but the object that it returns might be mutable, so the caller's annotation does not cover it.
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
    // :: error: (purity.incorrect.sideeffectsonly)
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
