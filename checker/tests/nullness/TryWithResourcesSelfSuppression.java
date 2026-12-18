import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;

// A try-with-resources statement suppresses an exception that close() throws by calling
// addSuppressed() on the primary exception.  If close() throws the primary exception itself, then
// addSuppressed() throws an IllegalArgumentException, which replaces the primary exception.  That
// is possible only if close() might throw an exception whose type is a possible type of the primary
// exception.
public class TryWithResourcesSelfSuppression {

  static class MyException extends Exception {}

  interface Resource extends AutoCloseable {
    @Override
    void close();
  }

  interface ResourceThrowingMyException extends AutoCloseable {
    @Override
    void close() throws MyException;
  }

  static class OtherException extends Exception {}

  interface GenericResource<E extends Exception> extends AutoCloseable {
    @Override
    void close() throws E;
  }

  void selfSuppression(Resource r, NullPointerException ex) {
    @Nullable Object o = "";
    try {
      try (r) {
        o = null;
        throw ex;
      }
    } catch (IllegalArgumentException e) {
      // The handler is reachable only through the addSuppressed() call.  The primary exception is
      // a NullPointerException, which close() might throw.
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  // In the next two methods, the primary exception is always a MyException:  the inner catch
  // clause catches every unchecked exception that the try block throws.  The inner catch clause
  // makes o non-null before the return statement, so o is non-null on the path on which the
  // normal-path close() throws an IllegalArgumentException.

  void selfSuppressionOfCheckedException(ResourceThrowingMyException r, MyException ex)
      throws MyException {
    @Nullable Object o = "";
    try {
      try (r) {
        try {
          o = null;
          throw ex;
        } catch (RuntimeException | Error e) {
          o = "";
          return;
        }
      }
    } catch (IllegalArgumentException e) {
      // close() might throw the primary exception itself, so the handler is reachable through the
      // addSuppressed() call.
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  void noSelfSuppression(Resource r, MyException ex) throws MyException {
    @Nullable Object o = "";
    try {
      try (r) {
        try {
          o = null;
          throw ex;
        } catch (RuntimeException | Error e) {
          o = "";
          return;
        }
      }
    } catch (IllegalArgumentException e) {
      // close() cannot throw a MyException, so it cannot throw the primary exception, and the
      // addSuppressed() call does not throw.
      o.toString();
    }
  }

  // For a GenericResource<OtherException>, the throws clause of close() is OtherException.  But
  // javac accepts, with an unchecked warning, an override of close() that throws any Exception, as
  // UncheckedOverride does.  So close() might throw the primary exception, a MyException.
  void selfSuppressionForGenericResourceOfOtherException(
      GenericResource<OtherException> r, MyException ex) throws MyException, OtherException {
    @Nullable Object o = "";
    try {
      try (r) {
        try {
          o = null;
          throw ex;
        } catch (RuntimeException | Error e) {
          o = "";
          return;
        }
      }
    } catch (IllegalArgumentException e) {
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  @SuppressWarnings("unchecked") // The override throws an exception that E might not permit.
  static class UncheckedOverride<E extends Exception> implements GenericResource<E> {
    MyException toThrow = new MyException();

    @Override
    public void close() throws MyException {
      throw toThrow;
    }
  }

  // The type variables of the captured type GenericResource2<?, ?> might denote the same exception
  // class, so close() might throw the primary exception, even though javac gives the call the
  // empty throws clause.
  interface GenericResourceE<E extends Exception> extends AutoCloseable {
    @Override
    void close() throws E;
  }

  interface GenericResourceF<F extends Exception> extends AutoCloseable {
    @Override
    void close() throws F;
  }

  interface GenericResource2<E extends Exception, F extends Exception>
      extends GenericResourceE<E>, GenericResourceF<F> {}

  void selfSuppressionForCapturedTypeVariables(GenericResource2<?, ?> r, MyException ex)
      throws MyException {
    @Nullable Object o = "";
    try {
      try (r) {
        try {
          o = null;
          throw ex;
        } catch (RuntimeException | Error e) {
          o = "";
          return;
        }
      }
    } catch (IllegalArgumentException e) {
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  void selfSuppressionForGenericResource(GenericResource<MyException> r, MyException ex)
      throws MyException {
    @Nullable Object o = "";
    try {
      try (r) {
        try {
          o = null;
          throw ex;
        } catch (RuntimeException | Error e) {
          o = "";
          return;
        }
      }
    } catch (IllegalArgumentException e) {
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  interface ResourceThrowingOtherException extends AutoCloseable {
    @Override
    void close() throws OtherException;
  }

  // The effective throws clause of close() is empty:  it is the intersection of the clauses of the
  // two inherited declarations.
  interface ResourceThrowingNothing
      extends ResourceThrowingMyException, ResourceThrowingOtherException {}

  void noSelfSuppressionForTwoInheritedCloseMethods(ResourceThrowingNothing r, MyException ex)
      throws MyException {
    @Nullable Object o = "";
    try {
      try (r) {
        try {
          o = null;
          throw ex;
        } catch (RuntimeException | Error e) {
          o = "";
          return;
        }
      }
    } catch (IllegalArgumentException e) {
      // close() cannot throw a MyException, so it cannot throw the primary exception.
      o.toString();
    }
  }

  // Both inherited declarations of close() allow a MyException.
  interface ResourceThrowingException extends AutoCloseable {
    @Override
    void close() throws Exception;
  }

  interface ResourceThrowingMyExceptionTwice
      extends ResourceThrowingMyException, ResourceThrowingException {}

  void selfSuppressionForTwoInheritedCloseMethods(
      ResourceThrowingMyExceptionTwice r, MyException ex) throws MyException {
    @Nullable Object o = "";
    try {
      try (r) {
        try {
          o = null;
          throw ex;
        } catch (RuntimeException | Error e) {
          o = "";
          return;
        }
      }
    } catch (IllegalArgumentException e) {
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  // A MyException and an OtherException reach the same catch clause, but only a MyException can be
  // the exception that close() throws.  So they get different copies of the synthetic finally
  // block, and only the copy for MyException, in which o is non-null, reaches the
  // IllegalArgumentException handler through the addSuppressed() call.
  void selfSuppressionOnlyForTypesThatCloseThrows(
      ResourceThrowingMyException r, MyException ex, OtherException other, boolean b) {
    @Nullable Object o = "";
    try {
      try {
        try (r) {
          try {
            if (b) {
              throw ex;
            }
            o = null;
            throw other;
          } catch (RuntimeException | Error e) {
            o = "";
            return;
          }
        }
      } catch (MyException | OtherException e) {
        o = "";
      }
    } catch (IllegalArgumentException e) {
      o.toString();
    }
  }

  // Like selfSuppressionOnlyForTypesThatCloseThrows, but the exceptions pass through an inner
  // finally block before they reach the synthetic finally block.  The inner finally block gives a
  // MyException and an OtherException different copies, so that their stores do not merge before
  // the synthetic finally block separates them.
  void selfSuppressionOnlyForTypesThatCloseThrowsThroughInnerFinally(
      ResourceThrowingMyException r, MyException ex, OtherException other, boolean b) {
    @Nullable Object o = "";
    try {
      try {
        try (r) {
          try {
            try {
              if (b) {
                throw ex;
              }
              o = null;
              throw other;
            } finally {
              log();
            }
          } catch (RuntimeException | Error e) {
            o = "";
            return;
          }
        }
      } catch (MyException | OtherException e) {
        o = "";
      }
    } catch (IllegalArgumentException e) {
      o.toString();
    }
  }

  void mightThrow() throws IOException {}

  void log() {}

  // Like selfSuppressionOnlyForTypesThatCloseThrows, but the nested finally blocks at the beginning
  // use up CFGTranslationPhaseOne.EXTRA_EXCEPTIONAL_FINALLY_NODES_BUDGET, as in
  // FinallyCopyBudget.java.  The exception types that then reach a finally block share copies of
  // it, but a MyException and an OtherException still get different copies of the synthetic
  // finally block, because only a MyException can be the exception that close() throws.  If the
  // budget is increased, deepen the nesting so that it still uses up the budget.
  // The absence of a warning below does not distinguish a self-suppression edge that reaches the
  // handler with a non-null `o` from a missing edge.  Method selfSuppressionAfterBudgetIsUsedUp in
  // dataflow/tests/cfgconstruction/Test.java, which dataflow/src/test/java/cfgconstruction/
  // CFGConstruction.java checks, has the same structure; that check verifies that the budget is
  // used up, that the copy for the exception that close() throws has the IllegalArgumentException
  // edge, and that the copy for the other exception lacks it.
  void selfSuppressionOnlyForTypesThatCloseThrowsAfterBudgetIsUsedUp(
      ResourceThrowingMyException r, MyException ex, OtherException other, boolean b) {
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

    @Nullable Object o = "";
    try {
      try {
        try (r) {
          try {
            if (b) {
              throw ex;
            }
            o = null;
            throw other;
          } catch (RuntimeException | Error e) {
            o = "";
            return;
          }
        }
      } catch (MyException | OtherException e) {
        o = "";
      }
    } catch (IllegalArgumentException e) {
      o.toString();
    }
  }

  // The primary exception has a union type.  close() throws no checked exception, and neither
  // alternative of the union is unchecked, so close() cannot throw the primary exception.
  void noSelfSuppressionForUnionType(Resource r, MyException ex, OtherException other, boolean b)
      throws MyException, OtherException {
    @Nullable Object o = "";
    try {
      try {
        if (b) {
          throw ex;
        }
        throw other;
      } catch (MyException | OtherException e) {
        try (r) {
          try {
            o = null;
            throw e;
          } catch (RuntimeException | Error e2) {
            o = "";
            return;
          }
        }
      }
    } catch (IllegalArgumentException e) {
      o.toString();
    }
  }
}
