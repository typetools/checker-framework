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

  // The resource's type inherits two abstract close() methods, so the implicit close() call may
  // throw only the checked exceptions that both of them may throw:  none.
  public void closeInheritedFromTwoInterfaces(CloseThrowsBoth resource) {
    try (CloseThrowsBoth r = resource) {}
  }

  interface GenericResource<E extends Exception> extends AutoCloseable {
    @Override
    void close() throws E;
  }

  // As a member of GenericResource<RuntimeException>, close() throws no checked exception.
  public void closeOfParameterizedType(GenericResource<RuntimeException> resource) {
    try (GenericResource<RuntimeException> r = resource) {}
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
}
