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
