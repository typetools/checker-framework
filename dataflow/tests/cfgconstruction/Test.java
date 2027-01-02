import java.io.IOException;
import java.util.Iterator;
import java.util.List;

public class Test {

  public void manyNestedTryFinallyBlocks() {
    try {
      System.out.println("!");
    } finally {
      try {
        System.out.println("!");
      } finally {
        try {
          System.out.println("!");
        } finally {
          try {
            System.out.println("!");
          } finally {
            try {
              System.out.println("!");
            } finally {
              System.out.println("!");
            }
          }
        }
      }
    }
  }

  public Runnable lambdaAndClassInFinallyBlock(boolean b) {
    try {
      if (b) {
        return null;
      }
      System.out.println("!");
    } finally {
      Runnable r = () -> System.out.println("!");
      class Local {}
      r.run();
    }
    return null;
  }

  // The CFG contains a call to Integer.valueOf() and a call to intValue().
  public void boxAndUnbox(int i) {
    Integer boxed = i;
    int unboxed = boxed;
  }

  void mightThrow() throws IOException {}

  void log() {}

  // The call of mightThrow() has two exceptional edges to the catch block, labeled IOException and
  // RuntimeException.  A backward live-variable analysis finds y live before the call, because the
  // catch block reads y.
  public void backwardStoreAlongSeveralLabels(Object y) {
    try {
      mightThrow();
    } catch (Exception e) {
      Object copy = y;
    }
  }

  // The finally block that assigns `finished` has one exceptional copy, which rethrows
  // IOException, RuntimeException, and Error to three different catch blocks.  The nested finally
  // blocks before it use up CFGTranslationPhaseOne.EXTRA_EXCEPTIONAL_FINALLY_NODES_BUDGET.  If the
  // budget is increased, deepen their nesting so that they still use it up.  This method is like
  // the method in checker/tests/nullness/FinallyCopyBudget.java.  Its end is like method
  // finallyCopyForEachCatchBlock, where the budget is not used up.
  public void finallyCopyAfterBudgetIsUsedUp() {
    try {
      try {
        mightThrow();
      } finally {
        try {
          try {
            mightThrow();
          } finally {
            try {
              try {
                mightThrow();
              } finally {
                try {
                  try {
                    mightThrow();
                  } finally {
                    try {
                      try {
                        mightThrow();
                      } finally {
                        try {
                          try {
                            mightThrow();
                          } finally {
                            try {
                              try {
                                mightThrow();
                              } finally {
                                log();
                              }
                            } catch (IOException e) {
                            }
                          }
                        } catch (IOException e) {
                        }
                      }
                    } catch (IOException e) {
                    }
                  }
                } catch (IOException e) {
                }
              }
            } catch (IOException e) {
            }
          }
        } catch (IOException e) {
        }
      }
    } catch (IOException e) {
    }

    boolean finished = false;
    try {
      try {
        try {
          try {
            mightThrow();
          } finally {
            finished = true;
          }
        } catch (IOException e) {
        }
      } catch (RuntimeException e) {
      }
    } catch (Error e) {
    }
  }

  // The finally block that assigns `finished` has three exceptional copies, one for each of
  // IOException, RuntimeException, and Error, because each of them is rethrown to a different
  // catch block.
  public void finallyCopyForEachCatchBlock() {
    boolean finished = false;
    try {
      try {
        try {
          try {
            mightThrow();
          } finally {
            finished = true;
          }
        } catch (IOException e) {
        }
      } catch (RuntimeException e) {
      }
    } catch (Error e) {
    }
  }

  static class CloseException1 extends Exception {}

  static class CloseException2 extends Exception {}

  interface CloseThrows1 extends AutoCloseable {
    @Override
    void close() throws CloseException1;
  }

  interface CloseThrows2 extends AutoCloseable {
    @Override
    void close() throws CloseException2;
  }

  interface CloseThrowsBoth extends CloseThrows1, CloseThrows2 {}

  // The resource's type inherits two abstract close() methods, so the implicit close() call can
  // throw only the checked exceptions that both of them can throw:  none.
  public void closeInheritedFromTwoInterfaces(CloseThrowsBoth resource) {
    try (CloseThrowsBoth r = resource) {}
  }

  // The resource's type is an intersection type, so, as javac does, the implicit close() call can
  // throw the checked exceptions of the close() method of each bound:  both CloseException1 and
  // CloseException2.
  public void closeOfIntersectionType(Object resource) {
    try (var r = (CloseThrows1 & CloseThrows2) resource) {
    } catch (CloseException1 e) {
    } catch (CloseException2 e) {
    }
  }

  static class CloseableException1 extends Exception implements CloseThrows1, CloseThrows2 {
    @Override
    public void close() {}
  }

  static class CloseableException2 extends Exception implements CloseThrows1, CloseThrows2 {
    @Override
    public void close() {}
  }

  void mightThrowCloseableException() throws CloseableException1, CloseableException2 {}

  // The type of e is a union type, whose least upper bound is the intersection type
  // `Exception & CloseThrows1 & CloseThrows2`.  So, as javac does, the implicit close() call can
  // throw the checked exceptions of the close() method of each bound:  both CloseException1 and
  // CloseException2.
  public void closeOfMultiCatchParameter() {
    try {
      mightThrowCloseableException();
    } catch (CloseableException1 | CloseableException2 e) {
      try (e) {
      } catch (CloseException1 e1) {
      } catch (CloseException2 e2) {
      }
    }
  }

  interface CloseThrowsUnchecked extends AutoCloseable {
    @Override
    void close() throws IllegalStateException;
  }

  // The implicit close() call throws IllegalStateException, which is unchecked.
  public void closeThrowingUncheckedException(CloseThrowsUnchecked resource) {
    try (CloseThrowsUnchecked r = resource) {}
  }

  interface CloseThrowsExceptionAndIOException1 extends AutoCloseable {
    @Override
    void close() throws Exception, IOException;
  }

  interface CloseThrowsExceptionAndIOException2 extends AutoCloseable {
    @Override
    void close() throws Exception, IOException;
  }

  interface CloseThrowsExceptionAndIOExceptionBoth
      extends CloseThrowsExceptionAndIOException1, CloseThrowsExceptionAndIOException2 {}

  // The resource's type inherits two abstract close() methods that both throw Exception and
  // IOException.  Each of the two types labels an exceptional edge of the implicit close() call.
  public void closeMergedWithSubtypeLabels(CloseThrowsExceptionAndIOExceptionBoth resource)
      throws Exception {
    try (CloseThrowsExceptionAndIOExceptionBoth r = resource) {}
  }

  interface CloseThrowsIllegalArgumentAndNumberFormat1 extends AutoCloseable {
    @Override
    void close() throws IllegalArgumentException, NumberFormatException;
  }

  interface CloseThrowsIllegalArgumentAndNumberFormat2 extends AutoCloseable {
    @Override
    void close() throws IllegalArgumentException, NumberFormatException;
  }

  interface CloseThrowsIllegalArgumentAndNumberFormatBoth
      extends CloseThrowsIllegalArgumentAndNumberFormat1,
          CloseThrowsIllegalArgumentAndNumberFormat2 {}

  // The resource's type inherits two abstract close() methods that both throw
  // IllegalArgumentException and its subtype NumberFormatException.  Each of the two types labels
  // an exceptional edge of the implicit close() call.
  public void closeMergedWithUncheckedSubtypeLabels(
      CloseThrowsIllegalArgumentAndNumberFormatBoth resource) {
    try (CloseThrowsIllegalArgumentAndNumberFormatBoth r = resource) {}
  }

  interface CloseThrowsIllegalStateOnly extends AutoCloseable {
    @Override
    void close() throws IllegalStateException;
  }

  interface CloseThrowsNothingMerged extends AutoCloseable {
    @Override
    void close();
  }

  interface CloseThrowsIllegalStateInOneOnly
      extends CloseThrowsIllegalStateOnly, CloseThrowsNothingMerged {}

  // The resource's type inherits two abstract close() methods, only one of which declares
  // IllegalStateException.  That unchecked type still labels an exceptional edge of the implicit
  // close() call, though the intersection of the two throws clauses is empty.
  public void closeMergedWithOneSidedUncheckedLabel(CloseThrowsIllegalStateInOneOnly resource) {
    try (CloseThrowsIllegalStateInOneOnly r = resource) {}
  }

  abstract static class AbstractCloseThrowsNothing implements AutoCloseable {
    @Override
    public abstract void close();
  }

  interface CloseThrowsIOException extends AutoCloseable {
    @Override
    void close() throws IOException;
  }

  // The class's abstract close() does not override the interface's close(), because the class does
  // not implement the interface.
  abstract static class AbstractClassAndInterface extends AbstractCloseThrowsNothing
      implements CloseThrowsIOException {}

  // The resource's type inherits an abstract close() from a class and another from an interface, so
  // the implicit close() call can throw only the checked exceptions that both of them can throw:
  // none.  Method resolution chooses the interface's close(), whose declaration throws IOException.
  public void closeOfAbstractClassAndInterface(AbstractClassAndInterface resource) {
    try (AbstractClassAndInterface r = resource) {}
  }

  interface GenericResource<E extends Exception> extends AutoCloseable {
    @Override
    void close() throws E;
  }

  // As a member of GenericResource<RuntimeException>, close() throws no checked exception.
  public void closeOfParameterizedType(GenericResource<RuntimeException> resource) {
    try (GenericResource<RuntimeException> r = resource) {}
  }

  // As a member of GenericResource<IOException>, close() throws IOException.
  public void closeOfParameterizedTypeThrowingIOException(GenericResource<IOException> resource) {
    try (GenericResource<IOException> r = resource) {
    } catch (IOException e) {
    }
  }

  // An explicit call of close() on a GenericResource<RuntimeException> throws no checked exception.
  public void explicitCloseOfParameterizedType(GenericResource<RuntimeException> resource) {
    resource.close();
  }

  // An explicit call of close() on a GenericResource<IOException> throws IOException.
  public void explicitCloseOfParameterizedTypeThrowingIOException(
      GenericResource<IOException> resource) {
    try {
      resource.close();
    } catch (IOException e) {
    }
  }

  // The same as closeOfTwoCapturedTypeVariables, but the call is explicit.
  public void explicitCloseOfTwoCapturedTypeVariables(
      CloseThrowsBothTypeVariables<? extends IOException, ?> resource) {
    try {
      resource.close();
    } catch (RuntimeException e) {
    } catch (Exception e) {
    }
  }

  // The same as closeOfTypeVariablesWithDisjointBounds, but the call is explicit.
  public <E extends CloseException1, F extends CloseException2>
      void explicitCloseOfTypeVariablesWithDisjointBounds(
          CloseThrowsBothTypeVariables<E, F> resource) {
    resource.close();
  }

  interface ReadThrowsTypeVariable1<E extends Exception> {
    void read(String arg) throws E;
  }

  interface ReadThrowsTypeVariable2<F extends Exception> {
    void read(String arg) throws F;
  }

  interface ReadThrowsBothTypeVariables<E extends Exception, F extends Exception>
      extends ReadThrowsTypeVariable1<E>, ReadThrowsTypeVariable2<F> {}

  // The type variables might denote the same subclass of IOException.  The called method has a
  // formal parameter.
  public <E extends IOException, F extends Exception> void callWithArgumentOfTwoTypeVariables(
      ReadThrowsBothTypeVariables<E, F> reader) {
    try {
      reader.read("");
    } catch (RuntimeException e) {
    } catch (Exception e) {
    }
  }

  interface InferredThrows1 {
    <X extends Exception> void inferred() throws X;
  }

  interface InferredThrows2 {
    <Y extends Exception> void inferred() throws Y;
  }

  interface InferredThrowsBoth extends InferredThrows1, InferredThrows2 {}

  // Both declarations throw their type parameter, for which javac infers RuntimeException, so the
  // call throws no checked exception.
  public void callOfMergedMethodThrowingInferredTypeVariable(InferredThrowsBoth i) {
    i.inferred();
  }

  static <X extends Exception> void throwsTypeVariable() throws X {}

  // javac infers RuntimeException for X (JLS 18.1.3, 18.4), so the call throws no checked
  // exception.
  public void callOfMethodThrowingInferredTypeVariable() {
    throwsTypeVariable();
  }

  static class ThrowingConstructor<E extends Exception> {
    ThrowingConstructor() throws E {}
  }

  // As a constructor of ThrowingConstructor<RuntimeException>, the constructor throws no checked
  // exception.
  public void constructorOfParameterizedType() {
    new ThrowingConstructor<RuntimeException>();
  }

  // The instance initializer of the anonymous class throws IOException, so the object creation
  // throws IOException to the catch block.
  public void anonymousClassInitializerThrowing(boolean fail) {
    try {
      new Object() {
        {
          if (fail) {
            throw new IOException();
          }
        }
      };
    } catch (IOException e) {
    }
  }

  // The object creation throws the IOException of the instance initializer of the anonymous
  // class.  As a constructor of ThrowingConstructor<RuntimeException>, the superclass constructor
  // throws no checked exception, so the object creation does not throw its type variable E.
  public void anonymousSubclassOfParameterizedTypeInitializerThrowing(boolean fail) {
    try {
      new ThrowingConstructor<RuntimeException>() {
        {
          if (fail) {
            throw new IOException();
          }
        }
      };
    } catch (IOException e) {
    }
  }

  interface Marker {}

  // As a member of GenericResource<T>, close() throws T, whose bound is a subtype of
  // RuntimeException, so close() throws no checked exception.
  public <T extends RuntimeException & Marker>
      void closeThrowingUncheckedTypeVariableWithIntersectionBound(GenericResource<T> resource) {
    try (GenericResource<T> r = resource) {}
  }

  // As a member of GenericResource<T>, close() throws T, which is checked.
  public <T extends Exception & Marker> void closeThrowingCheckedTypeVariableWithIntersectionBound(
      GenericResource<T> resource) {
    try (GenericResource<T> r = resource) {
    } catch (Exception e) {
    }
  }

  interface CloseThrowsTypeVariable1<E extends Exception> extends AutoCloseable {
    @Override
    void close() throws E;
  }

  interface CloseThrowsTypeVariable2<F extends Exception> extends AutoCloseable {
    @Override
    void close() throws F;
  }

  interface CloseThrowsBothTypeVariables<E extends Exception, F extends Exception>
      extends CloseThrowsTypeVariable1<E>, CloseThrowsTypeVariable2<F> {}

  // Neither of E and F is a subtype of the other, so javac requires no handler for the implicit
  // close() call.  But E and F might denote the same subclass of IOException, so the call can throw
  // IOException, and it has an edge for the erasure IOException to the catch block for Exception.
  // The unchecked exceptions go to the catch block for RuntimeException.
  public <E extends IOException, F extends IOException> void closeOfTwoTypeVariables(
      CloseThrowsBothTypeVariables<E, F> resource) {
    try (CloseThrowsBothTypeVariables<E, F> r = resource) {
    } catch (RuntimeException e) {
    } catch (Exception e) {
    }
  }

  // The same, but for the captured type variables of a wildcard-parameterized type, whose bound is
  // Exception.
  public void closeOfTwoUnboundedCapturedTypeVariables(
      CloseThrowsBothTypeVariables<?, ?> resource) {
    try (CloseThrowsBothTypeVariables<?, ?> r = resource) {
    } catch (RuntimeException e) {
    } catch (Exception e) {
    }
  }

  // The same, but the type variables are captured.  The upper bound of the first is IOException,
  // and that of the second is Exception.
  public void closeOfTwoCapturedTypeVariables(
      CloseThrowsBothTypeVariables<? extends IOException, ?> resource) {
    try (CloseThrowsBothTypeVariables<? extends IOException, ?> r = resource) {
    } catch (RuntimeException e) {
    } catch (Exception e) {
    }
  }

  // The type variable F might denote IOException, though javac considers it unrelated to
  // IOException.
  public <F extends Exception> void closeOfClassAndTypeVariable(
      CloseThrowsBothTypeVariables<IOException, F> resource) {
    try (CloseThrowsBothTypeVariables<IOException, F> r = resource) {
    } catch (RuntimeException e) {
    } catch (Exception e) {
    }
  }

  // No class is a subclass of both CloseException1 and CloseException2, so the implicit close()
  // call can throw no checked exception.
  public <E extends CloseException1, F extends CloseException2>
      void closeOfTypeVariablesWithDisjointBounds(CloseThrowsBothTypeVariables<E, F> resource) {
    try (CloseThrowsBothTypeVariables<E, F> r = resource) {}
  }

  // Both declarations of close() throw E.
  public <E extends IOException> void closeOfSameTypeVariable(
      CloseThrowsBothTypeVariables<E, E> resource) {
    try (CloseThrowsBothTypeVariables<E, E> r = resource) {
    } catch (IOException e) {
    }
  }

  interface CloseThrowsIOExceptionOverride<E extends Exception> extends GenericResource<E> {
    // An unchecked override:  IOException is allowed by the erasure of E, but not by E.
    @Override
    void close() throws IOException;
  }

  // The implicit close() call invokes the overriding declaration, which throws IOException.  The
  // overridden declaration, which throws CloseException1 as a member of this type, does not
  // matter.
  public void closeOfOverridingDeclaration(
      CloseThrowsIOExceptionOverride<CloseException1> resource) {
    try (CloseThrowsIOExceptionOverride<CloseException1> r = resource) {
    } catch (IOException e) {
    }
  }

  interface GenericCloseThrowsIOException<T> {
    <U> void close() throws IOException;
  }

  // As a member of this type, the close() of the raw supertype is erased to
  // `void close() throws IOException`, so it has the same signature as GenericResource's close().
  @SuppressWarnings("rawtypes")
  interface CloseThrowsTypeVariableAndRawGeneric<E extends Exception>
      extends GenericResource<E>, GenericCloseThrowsIOException {}

  // javac merges the two declarations of close(), starting from GenericCloseThrowsIOException's.
  // Because that declaration is generic, javac erases GenericResource's `throws E` to
  // `throws Exception` before intersecting it with `throws IOException`, so the implicit close()
  // call throws IOException.  Starting from GenericResource's declaration, which is not generic,
  // would intersect `throws E` with `throws IOException` and lose the IOException edge.  This test
  // uses the type variable E, not a type argument such as IOException, because substituting
  // IOException for E would make the two throws clauses agree.
  public <E extends Exception> void closeOfTypeVariableAndRawGeneric(
      CloseThrowsTypeVariableAndRawGeneric<E> resource) {
    try (CloseThrowsTypeVariableAndRawGeneric<E> r = resource) {
    } catch (IOException e) {
    }
  }

  static class ExceptionA extends Exception {}

  static class ExceptionB extends Exception {}

  void mightThrowAOrB() throws ExceptionA, ExceptionB {}

  // The statement `throw e` throws the union type `ExceptionA | ExceptionB`.  The catch block for
  // ExceptionA catches the first alternative, so of the two alternatives, only ExceptionB reaches
  // the finally block and leaves the method.
  public void rethrowUnionPartlyCaught() throws ExceptionB {
    try {
      try {
        try {
          mightThrowAOrB();
        } catch (ExceptionA | ExceptionB e) {
          throw e;
        }
      } catch (ExceptionA e) {
      }
    } finally {
      log();
    }
  }

  // The loop unboxes each element:  next() returns Integer, and the loop variable is an int.
  public void enhancedForUnboxing(List<Integer> list) {
    for (int x : list) {}
  }

  abstract static class IntegerIterable<I extends Iterator<Integer>> implements Iterable<Integer> {
    @Override
    public abstract I iterator();
  }

  // iterator() returns a type variable, whose Iterator supertype is Iterator<Integer>.
  public <I extends Iterator<Integer>> void enhancedForUnboxingIteratorTypeVariable(
      IntegerIterable<I> iterable) {
    for (int x : iterable) {}
  }

  // The element type is a wildcard whose upper bound is Integer, so the loop unboxes each element
  // and widens it to long.
  public void enhancedForUnboxingWildcard(List<? extends Integer> list) {
    for (long x : list) {}
  }

  // The element type is a wildcard whose upper bound is the type variable N, whose upper bound is
  // Integer.  next() returns N, and the loop unboxes each element and widens it to long.
  public <N extends Integer> void enhancedForUnboxingTypeVariableWildcard(List<? extends N> list) {
    for (long x : list) {}
  }

  // The element type is a wildcard whose upper bound is the type variable N, whose upper bound is
  // Integer.  The loop variable has the reference type N, so the loop does not unbox the element.
  public <N extends Integer> void enhancedForTypeVariableWildcard(List<? extends N> list) {
    for (N x : list) {}
  }

  @SuppressWarnings("rawtypes")
  abstract static class RawIntegerIterable<E extends Integer> implements Iterable<E> {
    @Override
    public abstract Iterator iterator();
  }

  // iterator() returns a raw Iterator, so the loop's iterator has type Iterator<X>, where the
  // iterable's type is a subtype of Iterable<X> (JLS 14.14.2).  X is the capture of the wildcard,
  // whose upper bound is the bound of E, Integer, so the loop unboxes each element.
  public void enhancedForUnboxingRawIterator(RawIntegerIterable<?> iterable) {
    for (int x : iterable) {}
  }

  // The same, but the iterable's type is a type variable, whose bound is not captured.
  public <T extends RawIntegerIterable<?>> void enhancedForUnboxingRawIteratorTypeVariable(
      T iterable) {
    for (int x : iterable) {}
  }

  @SuppressWarnings("rawtypes")
  abstract static class RawIntegerSerializableIterable<E extends Integer & java.io.Serializable>
      implements Iterable<E> {
    @Override
    public abstract Iterator iterator();
  }

  // The same as enhancedForUnboxingRawIterator, but the upper bound of the capture of the wildcard
  // is the intersection type `Integer & Serializable`, not the wildcard's bound Number.
  public void enhancedForUnboxingRawIteratorIntersectionBound(
      RawIntegerSerializableIterable<? extends Number> iterable) {
    for (int x : iterable) {}
  }

  abstract static class NumberIterable<E extends Number> implements Iterable<E> {}

  // The element type is a wildcard with a lower bound.  Integer is not an upper bound of the
  // element, so next() returns the upper bound of the type parameter E, which is Number.
  public void enhancedForSuperWildcard(NumberIterable<? super Integer> iterable) {
    for (Object o : iterable) {}
  }

  // The element type is an unbounded wildcard, so next() returns the upper bound of the type
  // parameter E, which is Number.
  public void enhancedForUnboundedWildcard(NumberIterable<?> iterable) {
    for (Object o : iterable) {}
  }

  static class IteratorBase {}

  interface BaseFirstIterable<I extends IteratorBase & Iterator<String>> extends Iterable<String> {
    @Override
    I iterator();
  }

  // The receiver is raw, so the return type of iterator() is the erasure of I, which is
  // IteratorBase, not an Iterator.  The loop's iterator has the raw type Iterator, so next()
  // returns Object.
  @SuppressWarnings("rawtypes")
  public void enhancedForErasedIteratorNotIterator(BaseFirstIterable iterable) {
    for (Object o : iterable) {}
  }

  @SuppressWarnings({"rawtypes", "serial"})
  abstract static class RawBaseFirstIterableException extends Exception
      implements BaseFirstIterable {}

  @SuppressWarnings("serial")
  abstract static class RawBaseFirstIterableExceptionA extends RawBaseFirstIterableException {}

  @SuppressWarnings("serial")
  abstract static class RawBaseFirstIterableExceptionB extends RawBaseFirstIterableException {}

  void mightThrowRawBaseFirstIterables()
      throws RawBaseFirstIterableExceptionA, RawBaseFirstIterableExceptionB {}

  // The same, for a multi-catch parameter, whose members are those of the least upper bound of its
  // alternatives, which implements the raw type BaseFirstIterable.
  public void enhancedForErasedIteratorNotIteratorMultiCatch() {
    try {
      mightThrowRawBaseFirstIterables();
    } catch (RawBaseFirstIterableExceptionA | RawBaseFirstIterableExceptionB e) {
      for (Object o : e) {}
    }
  }

  // The body of the loop is empty, so the loop is 1 empty block whose successor is itself.
  public void emptyInfiniteLoop() {
    for (; ; ) {}
  }

  // The loop is a cycle of empty blocks.
  public void continueInfiniteLoop() {
    for (; ; ) {
      continue;
    }
  }

  // The loops are a cycle of empty blocks.
  public void nestedContinueInfiniteLoop() {
    outer:
    for (; ; ) {
      for (; ; ) {
        continue outer;
      }
    }
  }

  // Several blocks, one of which is a conditional block, precede a cycle of empty blocks.
  public void continueInfiniteLoopAfterIf(boolean b) {
    if (b) {
      log();
    }
    for (; ; ) {
      continue;
    }
  }
}
