import java.io.FileNotFoundException;
import java.io.IOException;
import java.sql.SQLException;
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

  interface Tagged {}

  // A final class that does not implement Tagged, so no instance of it is a Tagged.
  static final class UntaggedException extends IOException {}

  interface TaggedResource<E extends IOException & Tagged> extends AutoCloseable {
    @Override
    void close() throws E;
  }

  public void throwUntagged() throws UntaggedException {}

  // The throws clause of close() permits only a Tagged, not the UntaggedException that the try
  // block throws.  But an override that javac accepts with an unchecked warning might throw any
  // IOException.  So the addSuppressed() call for that primary exception might throw
  // IllegalArgumentException.
  public <E extends IOException & Tagged> void selfSuppressionIntersectionBound(
      TaggedResource<E> resource) throws IOException {
    try (TaggedResource<E> r = resource) {
      throwUntagged();
    }
  }

  static final class FinalGenericResource<E extends IOException> implements AutoCloseable {
    @Override
    public void close() throws E {}
  }

  // As in selfSuppressionIntersectionBound, close() might throw the UntaggedException that the try
  // block throws, though the substituted throws clause permits only an IntegerTaggedException.  No
  // override of close() can exist, because its class is final, but the body of such a close() might
  // call a method whose override throws any IOException; javac accepts that override with an
  // unchecked warning.  So the addSuppressed() call for that primary exception might throw
  // IllegalArgumentException.
  public void selfSuppressionFinalResource(FinalGenericResource<IntegerTaggedException> resource)
      throws IOException {
    try (FinalGenericResource<IntegerTaggedException> r = resource) {
      throwUntagged();
    }
  }

  interface CloseThrowsUntagged extends AutoCloseable {
    @Override
    void close() throws UntaggedException;
  }

  public <E extends IOException & Tagged> void throwTagged() throws E {}

  // close() cannot throw the primary exception of type E that the try block throws, because an
  // UntaggedException is not a Tagged.  So the addSuppressed() call for that primary exception
  // cannot throw IllegalArgumentException.
  public <E extends IOException & Tagged> void selfSuppressionIntersectionPrimary(
      CloseThrowsUntagged resource) throws IOException {
    try (CloseThrowsUntagged r = resource) {
      this.<E>throwTagged();
    }
  }

  interface Tag<T> {}

  // A final class that implements Tag<Integer>, so no instance of it is a Tag<String>.
  static final class IntegerTaggedException extends IOException implements Tag<Integer> {}

  // A final class that implements Tag<String>.
  static final class StringTaggedException extends IOException implements Tag<String> {}

  interface CloseThrowsIntegerTagged extends AutoCloseable {
    @Override
    void close() throws IntegerTaggedException;
  }

  interface CloseThrowsStringTagged extends AutoCloseable {
    @Override
    void close() throws StringTaggedException;
  }

  public <E extends IOException & Tag<String>> void throwStringTagged() throws E {}

  // close() cannot throw the primary exception of type E that the try block throws, because an
  // IntegerTaggedException is not a Tag<String>, although it is a Tag.  So the addSuppressed()
  // call for that primary exception cannot throw IllegalArgumentException.
  public <E extends IOException & Tag<String>> void selfSuppressionParameterizedPrimary(
      CloseThrowsIntegerTagged resource) throws IOException {
    try (CloseThrowsIntegerTagged r = resource) {
      this.<E>throwStringTagged();
    }
  }

  // A non-final class that implements Tag<Integer>.  No subclass of it can implement Tag<String>,
  // because a class cannot implement two different parameterizations of Tag.
  static class IntegerTaggedNonFinalException extends IOException implements Tag<Integer> {}

  interface CloseThrowsIntegerTaggedNonFinal extends AutoCloseable {
    @Override
    void close() throws IntegerTaggedNonFinalException;
  }

  // Like selfSuppressionParameterizedPrimary, but the exception that close() throws is not final.
  // Still, no IntegerTaggedNonFinalException is a Tag<String>.  So the addSuppressed() call for
  // that primary exception cannot throw IllegalArgumentException.
  public <E extends IOException & Tag<String>> void selfSuppressionParameterizedPrimaryNonFinal(
      CloseThrowsIntegerTaggedNonFinal resource) throws IOException {
    try (CloseThrowsIntegerTaggedNonFinal r = resource) {
      this.<E>throwStringTagged();
    }
  }

  // close() might throw the primary exception of type E that the try block throws, because a
  // StringTaggedException is a Tag<String>.  So the addSuppressed() call for that primary
  // exception might throw IllegalArgumentException.
  public <E extends IOException & Tag<String>> void selfSuppressionParameterizedPrimaryMatching(
      CloseThrowsStringTagged resource) throws IOException {
    try (CloseThrowsStringTagged r = resource) {
      this.<E>throwStringTagged();
    }
  }

  public <E extends IOException & Tag<? extends Number>> void throwNumberTagged() throws E {}

  // Like selfSuppressionParameterizedPrimary, but the type argument in the bound is a wildcard.  A
  // StringTaggedException is not a Tag<? extends Number>.  So the addSuppressed() call for that
  // primary exception cannot throw IllegalArgumentException.
  public <E extends IOException & Tag<? extends Number>> void selfSuppressionWildcardPrimary(
      CloseThrowsStringTagged resource) throws IOException {
    try (CloseThrowsStringTagged r = resource) {
      this.<E>throwNumberTagged();
    }
  }

  // An IntegerTaggedException is a Tag<? extends Number>.  So the addSuppressed() call for that
  // primary exception might throw IllegalArgumentException.
  public <E extends IOException & Tag<? extends Number>>
      void selfSuppressionWildcardPrimaryMatching(CloseThrowsIntegerTagged resource)
          throws IOException {
    try (CloseThrowsIntegerTagged r = resource) {
      this.<E>throwNumberTagged();
    }
  }

  // A final class that implements the raw type Tag.  javac accepts an instance of it as an argument
  // of type `E extends IOException & Tag<String>`, with an unchecked warning.
  @SuppressWarnings("rawtypes")
  static final class RawTaggedException extends IOException implements Tag {}

  interface CloseThrowsRawTagged extends AutoCloseable {
    @Override
    void close() throws RawTaggedException;
  }

  // close() might throw the primary exception of type E that the try block throws, because a
  // RawTaggedException is assignable to Tag<String> by an unchecked conversion.  So the
  // addSuppressed() call for that primary exception might throw IllegalArgumentException.
  public <E extends IOException & Tag<String>> void selfSuppressionRawPrimary(
      CloseThrowsRawTagged resource) throws IOException {
    try (CloseThrowsRawTagged r = resource) {
      this.<E>throwStringTagged();
    }
  }

  // A RawTaggedException is also assignable to Tag<? extends Number> by an unchecked conversion.
  // So the addSuppressed() call for that primary exception might throw IllegalArgumentException.
  public <E extends IOException & Tag<? extends Number>> void selfSuppressionRawWildcardPrimary(
      CloseThrowsRawTagged resource) throws IOException {
    try (CloseThrowsRawTagged r = resource) {
      this.<E>throwNumberTagged();
    }
  }

  static class StringTaggedNonFinalException extends IOException implements Tag<String> {}

  interface CloseThrowsStringTaggedNonFinal extends AutoCloseable {
    @Override
    void close() throws StringTaggedNonFinalException;
  }

  // Like selfSuppressionWildcardPrimary, but the exception that close() throws is not final.
  // Still, no subclass of StringTaggedNonFinalException is a Tag<? extends Number>.  So the
  // addSuppressed() call for that primary exception cannot throw IllegalArgumentException.
  public <E extends IOException & Tag<? extends Number>>
      void selfSuppressionWildcardPrimaryNonFinal(CloseThrowsStringTaggedNonFinal resource)
          throws IOException {
    try (CloseThrowsStringTaggedNonFinal r = resource) {
      this.<E>throwNumberTagged();
    }
  }

  // An IntegerTaggedNonFinalException is a Tag<? extends Number>.  So the addSuppressed() call for
  // that primary exception might throw IllegalArgumentException.
  public <E extends IOException & Tag<? extends Number>>
      void selfSuppressionWildcardPrimaryNonFinalMatching(CloseThrowsIntegerTaggedNonFinal resource)
          throws IOException {
    try (CloseThrowsIntegerTaggedNonFinal r = resource) {
      this.<E>throwNumberTagged();
    }
  }

  @SuppressWarnings("rawtypes")
  static class RawTaggedNonFinalException extends IOException implements Tag {}

  interface CloseThrowsRawTaggedNonFinal extends AutoCloseable {
    @Override
    void close() throws RawTaggedNonFinalException;
  }

  // A RawTaggedNonFinalException is assignable to Tag<? extends Number> by an unchecked conversion.
  // So the addSuppressed() call for that primary exception might throw IllegalArgumentException.
  public <E extends IOException & Tag<? extends Number>>
      void selfSuppressionRawWildcardPrimaryNonFinal(CloseThrowsRawTaggedNonFinal resource)
          throws IOException {
    try (CloseThrowsRawTaggedNonFinal r = resource) {
      this.<E>throwNumberTagged();
    }
  }

  public <E extends IOException & Tag<? super Integer>> void throwSuperIntegerTagged() throws E {}

  // No subclass of StringTaggedNonFinalException is a Tag<? super Integer>.  So the addSuppressed()
  // call for that primary exception cannot throw IllegalArgumentException.
  public <E extends IOException & Tag<? super Integer>>
      void selfSuppressionSuperWildcardPrimaryNonFinal(CloseThrowsStringTaggedNonFinal resource)
          throws IOException {
    try (CloseThrowsStringTaggedNonFinal r = resource) {
      this.<E>throwSuperIntegerTagged();
    }
  }

  // The unchecked cast does not check the type argument of Tag, so the primary exception might be
  // an
  // IntegerTaggedException, which close() might throw.  So the addSuppressed() call for that
  // primary
  // exception might throw IllegalArgumentException.
  @SuppressWarnings("unchecked")
  public void selfSuppressionCastPrimary(CloseThrowsIntegerTagged resource, Object shared)
      throws IOException {
    try (CloseThrowsIntegerTagged r = resource) {
      throw (IOException & Tag<String>) shared;
    }
  }

  // Like selfSuppressionCastPrimary, but the exception that close() throws is not final.
  @SuppressWarnings("unchecked")
  public void selfSuppressionCastPrimaryNonFinal(
      CloseThrowsIntegerTaggedNonFinal resource, Object shared) throws IOException {
    try (CloseThrowsIntegerTaggedNonFinal r = resource) {
      throw (IOException & Tag<String>) shared;
    }
  }

  // Like selfSuppressionCastPrimary, but close() might throw any IOException.
  @SuppressWarnings("unchecked")
  public void selfSuppressionCastPrimaryIOException(CloseThrowsIOException resource, Object shared)
      throws IOException {
    try (CloseThrowsIOException r = resource) {
      throw (IOException & Tag<String>) shared;
    }
  }

  // The cast does check that the primary exception is a Tag, and an UntaggedException is not.  So
  // the addSuppressed() call for that primary exception cannot throw IllegalArgumentException.
  @SuppressWarnings("unchecked")
  public void selfSuppressionCastPrimaryUntagged(CloseThrowsUntagged resource, Object shared)
      throws IOException {
    try (CloseThrowsUntagged r = resource) {
      throw (IOException & Tag<String>) shared;
    }
  }

  // A sealed class whose only permitted subclass is a final class that does not implement Tagged,
  // so no instance of it is a Tagged.
  abstract static sealed class SealedCloseException extends IOException
      permits SealedUntaggedException {}

  static final class SealedUntaggedException extends SealedCloseException {}

  interface CloseThrowsSealed extends AutoCloseable {
    @Override
    void close() throws SealedCloseException;
  }

  // close() cannot throw the primary exception of type E that the try block throws, because no
  // SealedCloseException is a Tagged.  So the addSuppressed() call for that primary exception
  // cannot throw IllegalArgumentException.
  public <E extends IOException & Tagged> void selfSuppressionSealedClose(
      CloseThrowsSealed resource) throws IOException {
    try (CloseThrowsSealed r = resource) {
      this.<E>throwTagged();
    }
  }

  // A sealed generic interface.  Its only permitted subclass that is a Tag<String> is not an
  // OpenFailureException.
  sealed interface SealedTag<T> permits IntegerSealedTagException, StringSealedTagException {}

  static class OpenFailureException extends IOException {}

  static final class IntegerSealedTagException extends OpenFailureException
      implements SealedTag<Integer> {}

  static final class StringSealedTagException extends IOException implements SealedTag<String> {}

  interface CloseThrowsOpenFailure extends AutoCloseable {
    @Override
    void close() throws OpenFailureException;
  }

  public <E extends IOException & SealedTag<String>> void throwStringSealedTag() throws E {}

  // close() cannot throw the primary exception of type E that the try block throws:  the only
  // permitted subclass of SealedTag that is an OpenFailureException implements SealedTag<Integer>,
  // not SealedTag<String>.  So the addSuppressed() call for that primary exception cannot throw
  // IllegalArgumentException.
  public <E extends IOException & SealedTag<String>> void selfSuppressionSealedParameterized(
      CloseThrowsOpenFailure resource) throws IOException {
    try (CloseThrowsOpenFailure r = resource) {
      this.<E>throwStringSealedTag();
    }
  }

  // A sealed hierarchy in which several paths lead from SealedRoot to each final class.
  sealed interface SealedRoot permits SealedLeft, SealedRight {}

  sealed interface SealedLeft extends SealedRoot permits SealedBottom1, SealedBottom2 {}

  sealed interface SealedRight extends SealedRoot permits SealedBottom1, SealedBottom2 {}

  static final class SealedBottom1 extends IOException implements SealedLeft, SealedRight {}

  static final class SealedBottom2 extends NonFinalCloseException
      implements SealedLeft, SealedRight {}

  static class NonFinalCloseException extends IOException {}

  static class OtherNonFinalCloseException extends IOException {}

  interface CloseThrowsNonFinal extends AutoCloseable {
    @Override
    void close() throws NonFinalCloseException;
  }

  interface CloseThrowsOtherNonFinal extends AutoCloseable {
    @Override
    void close() throws OtherNonFinalCloseException;
  }

  public <E extends IOException & SealedRoot> void throwSealedRoot() throws E {}

  // close() cannot throw the primary exception of type E that the try block throws, because neither
  // final class in the sealed hierarchy is an OtherNonFinalCloseException.  So the addSuppressed()
  // call for that primary exception cannot throw IllegalArgumentException.
  public <E extends IOException & SealedRoot> void selfSuppressionSealedDiamond(
      CloseThrowsOtherNonFinal resource) throws IOException {
    try (CloseThrowsOtherNonFinal r = resource) {
      this.<E>throwSealedRoot();
    }
  }

  // close() might throw the primary exception of type E that the try block throws, because a
  // SealedBottom2 is a NonFinalCloseException.  So the addSuppressed() call for that primary
  // exception might throw IllegalArgumentException.
  public <E extends IOException & SealedRoot> void selfSuppressionSealedDiamondMatching(
      CloseThrowsNonFinal resource) throws IOException {
    try (CloseThrowsNonFinal r = resource) {
      this.<E>throwSealedRoot();
    }
  }

  interface Left {}

  interface Right {}

  // Each permitted subclass implements only one of Left and Right.
  abstract static sealed class SplitException extends IOException
      permits LeftException, RightException {}

  static final class LeftException extends SplitException implements Left {}

  static final class RightException extends SplitException implements Right {}

  interface CloseThrowsSplit extends AutoCloseable {
    @Override
    void close() throws SplitException;
  }

  // One permitted subclass implements both Left and Right.
  abstract static sealed class JointException extends IOException
      permits LeftOnlyException, LeftRightException {}

  static final class LeftOnlyException extends JointException implements Left {}

  static final class LeftRightException extends JointException implements Left, Right {}

  interface CloseThrowsJoint extends AutoCloseable {
    @Override
    void close() throws JointException;
  }

  public <E extends IOException & Left & Right> void throwLeftRight() throws E {}

  // close() cannot throw the primary exception of type E that the try block throws, because no
  // single permitted subclass of SplitException implements both Left and Right.  So the
  // addSuppressed() call for that primary exception cannot throw IllegalArgumentException.
  public <E extends IOException & Left & Right> void selfSuppressionSealedSplit(
      CloseThrowsSplit resource) throws IOException {
    try (CloseThrowsSplit r = resource) {
      this.<E>throwLeftRight();
    }
  }

  // A LeftRightException is both a Left and a Right.  So the addSuppressed() call for that primary
  // exception might throw IllegalArgumentException.
  public <E extends IOException & Left & Right> void selfSuppressionSealedJoint(
      CloseThrowsJoint resource) throws IOException {
    try (CloseThrowsJoint r = resource) {
      this.<E>throwLeftRight();
    }
  }

  sealed interface GenericRoot permits GenericLeaf {}

  // Every parameterization of GenericLeaf is a Tag<Integer>, whatever its type argument is.  The
  // raw type GenericLeaf is a subtype of the raw type Tag, but not of Tag<Integer>.
  non-sealed interface GenericLeaf<T> extends GenericRoot, Tag<Integer> {}

  public <E extends IOException & GenericRoot & Tag<String>> void throwGenericRootStringTagged()
      throws E {}

  // close() might throw the primary exception of type E that the try block throws, because a class
  // that implements the raw type GenericLeaf is assignable to Tag<String> by an unchecked
  // conversion.  So the addSuppressed() call for that primary exception might throw
  // IllegalArgumentException.
  public <E extends IOException & GenericRoot & Tag<String>> void selfSuppressionSealedGeneric(
      CloseThrowsIOException resource) throws IOException {
    try (CloseThrowsIOException r = resource) {
      this.<E>throwGenericRootStringTagged();
    }
  }

  public <E extends IOException & GenericRoot & Tag<Integer>> void throwGenericRootIntegerTagged()
      throws E {}

  // Some class might implement GenericLeaf and thus Tag<Integer>.  So the addSuppressed() call for
  // that primary exception might throw IllegalArgumentException.
  public <E extends IOException & GenericRoot & Tag<Integer>>
      void selfSuppressionSealedGenericMatching(CloseThrowsIOException resource)
          throws IOException {
    try (CloseThrowsIOException r = resource) {
      this.<E>throwGenericRootIntegerTagged();
    }
  }

  public <E extends IOException & GenericRoot> void throwGenericRoot() throws E {}

  // close() cannot throw the primary exception of type E that the try block throws, because no
  // subclass of StringTaggedNonFinalException, which implements Tag<String>, can implement
  // GenericLeaf, whether raw or parameterized.  So the addSuppressed() call for that primary
  // exception cannot throw IllegalArgumentException.
  public <E extends IOException & GenericRoot> void selfSuppressionSealedGenericNonFinal(
      CloseThrowsStringTaggedNonFinal resource) throws IOException {
    try (CloseThrowsStringTaggedNonFinal r = resource) {
      this.<E>throwGenericRoot();
    }
  }

  static class RightNonFinalException extends IOException implements Right {}

  sealed interface SplitRoot permits SplitLeft, SplitRight {}

  // Implements Left, but is not a RightNonFinalException.
  static final class SplitLeft extends IOException implements SplitRoot, Left {}

  // Is a RightNonFinalException, but does not implement Left.
  static final class SplitRight extends RightNonFinalException implements SplitRoot {}

  interface CloseThrowsRightNonFinal extends AutoCloseable {
    @Override
    void close() throws RightNonFinalException;
  }

  public <E extends IOException & SplitRoot & Left> void throwSplitLeft() throws E {}

  // close() cannot throw the primary exception of type E that the try block throws, because no
  // single permitted subclass of SplitRoot is both a Left and a RightNonFinalException.  So the
  // addSuppressed() call for that primary exception cannot throw IllegalArgumentException.
  public <E extends IOException & SplitRoot & Left> void selfSuppressionSealedSplitBound(
      CloseThrowsRightNonFinal resource) throws IOException {
    try (CloseThrowsRightNonFinal r = resource) {
      this.<E>throwSplitLeft();
    }
  }

  interface CloseThrowsFileNotFound extends AutoCloseable {
    @Override
    void close() throws FileNotFoundException;
  }

  interface CloseThrowsSQLException extends AutoCloseable {
    @Override
    void close() throws SQLException;
  }

  public void throwFileNotFound() throws FileNotFoundException {}

  // The close() method that runs overrides the close() method of both bounds, so it cannot throw a
  // FileNotFoundException, which SQLException does not permit.  So the addSuppressed() call for
  // that primary exception cannot throw IllegalArgumentException.
  public void selfSuppressionIntersectionResource(Object resource) throws Exception {
    try (var r = (CloseThrowsFileNotFound & CloseThrowsSQLException) resource) {
      throwFileNotFound();
    }
  }

  // Not a subtype of AutoCloseable.
  interface CloseThrowsNothingNotAutoCloseable {
    void close();
  }

  // javac resolves close() only in the bound that is a subtype of AutoCloseable, but the close()
  // method that runs also overrides CloseThrowsNothingNotAutoCloseable.close(), so it cannot throw
  // a FileNotFoundException.  So the addSuppressed() call for that primary exception cannot throw
  // IllegalArgumentException.
  public void selfSuppressionIntersectionResourceNotAutoCloseableBound(Object resource)
      throws Exception {
    try (var r = (CloseThrowsIOException & CloseThrowsNothingNotAutoCloseable) resource) {
      throwFileNotFound();
    }
  }

  // The close() method that runs might throw a FileNotFoundException, which both bounds permit.
  public void selfSuppressionIntersectionResourceMatching(Object resource) throws Exception {
    try (var r = (CloseThrowsFileNotFound & CloseThrowsIOException) resource) {
      throwFileNotFound();
    }
  }

  static class SelfSuppressedException extends Exception {}

  static class OtherPrimaryException extends Exception {}

  interface CloseThrowsSelfSuppressed extends AutoCloseable {
    @Override
    void close() throws SelfSuppressedException;
  }

  public void throwSelfSuppressed() throws SelfSuppressedException {}

  public void throwOtherPrimary() throws OtherPrimaryException {}

  // Like checker/tests/nullness/TryWithResourcesSelfSuppression.java, method
  // selfSuppressionOnlyForTypesThatCloseThrowsAfterBudgetIsUsedUp.  The nested finally blocks at
  // the beginning use up CFGTranslationPhaseOne.EXTRA_EXCEPTIONAL_FINALLY_NODES_BUDGET, as in
  // finallyCopyAfterBudgetIsUsedUp, so the finally block that assigns `finished` has one shared
  // exceptional copy.  Still, a SelfSuppressedException and an OtherPrimaryException get different
  // copies of the synthetic finally block of the try-with-resources statement, because only a
  // SelfSuppressedException can be the exception that close() throws.  If the budget is
  // increased, deepen the nesting so that it still uses up the budget.
  public void selfSuppressionAfterBudgetIsUsedUp(CloseThrowsSelfSuppressed resource, boolean b) {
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

    try {
      try {
        try (CloseThrowsSelfSuppressed r = resource) {
          if (b) {
            throwSelfSuppressed();
          } else {
            throwOtherPrimary();
          }
        }
      } catch (SelfSuppressedException | OtherPrimaryException e) {
      }
    } catch (IllegalArgumentException e) {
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
