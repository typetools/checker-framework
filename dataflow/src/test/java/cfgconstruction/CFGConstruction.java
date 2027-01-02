package cfgconstruction;

import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.UnionType;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.BackwardAnalysisImpl;
import org.checkerframework.dataflow.analysis.UnusedAbstractValue;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.block.RegularBlock;
import org.checkerframework.dataflow.cfg.block.SingleSuccessorBlock;
import org.checkerframework.dataflow.cfg.node.AddSuppressedMarkerNode;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.CatchMarkerNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MarkerNode;
import org.checkerframework.dataflow.cfg.node.MethodAccessNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode.BoxingConversion;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ThrowNode;
import org.checkerframework.dataflow.cfg.node.WideningConversionNode;
import org.checkerframework.dataflow.cfg.visualize.CFGVisualizeLauncher;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.livevariable.LiveVarStore;
import org.checkerframework.dataflow.livevariable.LiveVarTransfer;

public class CFGConstruction {

  /** Do not instantiate. */
  private CFGConstruction() {
    throw new Error("Do not instantiate");
  }

  public static void main(String[] args) {

    String inputFile = "Test.java";
    String clazz = "Test";

    ControlFlowGraph cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "manyNestedTryFinallyBlocks", clazz, /* analysis= */ null);
    cfg.checkInvariants();

    // The CFG builder translates the finally block several times, but the CFG lists each lambda
    // and class declaration in it once, so that each is analyzed once.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "lambdaAndClassInFinallyBlock", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    if (cfg.getDeclaredLambdas().size() != 1) {
      throw new Error("Expected 1 declared lambda, found " + cfg.getDeclaredLambdas());
    }
    if (cfg.getDeclaredClasses().size() != 1) {
      throw new Error("Expected 1 declared class, found " + cfg.getDeclaredClasses());
    }

    cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, "boxAndUnbox", clazz, null);
    cfg.checkInvariants();
    checkTreelessConversions(cfg);

    // Each exception type gets its own exceptional finally-block copy, because each goes to a
    // different catch block.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "finallyCopyForEachCatchBlock", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    List<ExceptionBlock> copyEnds = exceptionalCopyEnds(cfg);
    if (copyEnds.size() != 3) {
      throw new Error("Expected 3 exceptional copies, found " + copyEnds.size());
    }
    checkRethrowsToDistinctHandlers(copyEnds);
    checkCopiesRethrowWhatEntersThem(cfg, copyEnds, 1);

    // A qualified superclass constructor invocation such as `outer.super(mark())` tests `outer`
    // for null before it evaluates the arguments.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            "QualifiedSuperCall.java", "<init>", "QualifiedSuperCall", /* analysis= */ null);
    cfg.checkInvariants();
    Block receiverTest = blockWithMethodAccess(cfg, "<init>");
    Block argument = blockWithMethodAccess(cfg, "mark");
    if (!(receiverTest instanceof ExceptionBlock receiverTestBlock)) {
      throw new Error("Expected the test of `outer` for null to throw NullPointerException");
    }
    Set<Block> npeSuccessors = nullPointerExceptionSuccessors(receiverTestBlock);
    if (npeSuccessors.isEmpty()) {
      throw new Error("Expected the test of `outer` for null to throw NullPointerException");
    }
    // A null `outer` throws before mark() is called.
    for (Block npeSuccessor : npeSuccessors) {
      if (isReachable(npeSuccessor, argument)) {
        throw new Error("Expected a null `outer` not to reach the call of mark()");
      }
    }
    // Start from the normal successor, so that an exceptional path does not count.
    Block normalSuccessor = receiverTestBlock.getSuccessor();
    if (normalSuccessor == null || !isReachable(normalSuccessor, argument)) {
      throw new Error("Expected the test of `outer` for null to precede the call of mark()");
    }

    // After the budget for extra exceptional copies of finally blocks is used up, the exception
    // types share one copy, which rethrows each of them to its own catch block.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "finallyCopyAfterBudgetIsUsedUp", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    copyEnds = exceptionalCopyEnds(cfg);
    if (copyEnds.size() != 1) {
      throw new Error("Expected 1 shared exceptional copy, found " + copyEnds.size());
    }
    checkRethrowsToDistinctHandlers(copyEnds);
    checkCopiesRethrowWhatEntersThem(cfg, copyEnds, 3);

    // The implicit close() call of a try-with-resources statement throws the checked exceptions in
    // the effective throws clause of close(), as a member of the resource's type.
    //
    // Each key is a method name, and each value is the label of an exceptional edge that close()
    // in that method must have:  an unchecked exception in the throws clause of close().  The CFG
    // adds edges for RuntimeException and Error to every call, so those do not show that the
    // unchecked exception in the throws clause of close() is preserved.  In
    // closeThrowingUncheckedTypeVariableWithIntersectionBound, close() throws T, whose bound is
    // `RuntimeException & Marker`.
    Map<String, String> expectedUncheckedLabels =
        Map.of(
            "closeThrowingUncheckedException", "java.lang.IllegalStateException",
            "closeThrowingUncheckedTypeVariableWithIntersectionBound", "T");
    for (String methodName :
        List.of(
            "closeInheritedFromTwoInterfaces",
            "closeOfAbstractClassAndInterface",
            "closeOfParameterizedType",
            "closeOfTypeVariablesWithDisjointBounds",
            "closeThrowingUncheckedException",
            "closeThrowingUncheckedTypeVariableWithIntersectionBound")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      checkCloseThrowsNoCheckedException(cfg);
      String expectedUncheckedLabel = expectedUncheckedLabels.get(methodName);
      if (expectedUncheckedLabel != null) {
        // The declared unchecked exception labels an edge of each close() call, in addition to the
        // general RuntimeException edge.
        checkEveryCloseThrows(cfg, expectedUncheckedLabel);
      }
    }
    // If the resource's type inherits several close() methods, then each type that every one of
    // them throws labels its own edge, even if another such type is a supertype of it.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "closeMergedWithSubtypeLabels", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkEveryCloseThrows(cfg, "java.lang.Exception");
    checkEveryCloseThrows(cfg, "java.io.IOException");
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "closeMergedWithUncheckedSubtypeLabels", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkCloseThrowsNoCheckedException(cfg);
    checkEveryCloseThrows(cfg, "java.lang.IllegalArgumentException");
    checkEveryCloseThrows(cfg, "java.lang.NumberFormatException");
    // An unchecked type that only one of the inherited close() methods declares labels an edge.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "closeMergedWithOneSidedUncheckedLabel", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkCloseThrowsNoCheckedException(cfg);
    checkEveryCloseThrows(cfg, "java.lang.IllegalStateException");
    // If the resource's type is an intersection type, then the implicit close() call throws the
    // checked exceptions of the close() method of each bound, each to its own catch block.  The
    // same holds if the resource is a multi-catch parameter, whose type is a union type whose
    // least upper bound is an intersection type.
    for (String methodName : List.of("closeOfIntersectionType", "closeOfMultiCatchParameter")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      checkCloseThrowsEachCheckedExceptionToItsCatchBlock(
          cfg, Set.of("Test.CloseException1", "Test.CloseException2"), methodName);
    }
    // Each key is a method name, and each value is the expected label of the checked exceptional
    // edges of close() in that method.  In closeOfSameTypeVariable, both inherited declarations of
    // close() throw the type variable E, whose bound is IOException.  In
    // closeOfTypeVariableAndRawGeneric, javac erases `throws E` to `throws Exception` before
    // intersecting it with `throws IOException`.
    Map<String, String> expectedCheckedLabels =
        Map.of(
            "closeOfParameterizedTypeThrowingIOException", "java.io.IOException",
            "closeOfSameTypeVariable", "E",
            "closeOfOverridingDeclaration", "java.io.IOException",
            "closeOfTypeVariableAndRawGeneric", "java.io.IOException");
    for (Map.Entry<String, String> entry : expectedCheckedLabels.entrySet()) {
      String methodName = entry.getKey();
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      checkCloseThrowsCheckedExceptionTo(cfg, entry.getValue(), "java.io.IOException", methodName);
    }
    // In each of these methods, close() inherits two throws clauses, and neither thrown type is a
    // subtype of the other, so javac's merged close() throws no checked exception.  But two
    // unrelated type variables, or a type variable and a class, might denote the same exception
    // class at run time, so close() throws the more specific of their erasures.  That edge leads to
    // the catch block for Exception.
    Map<String, String> expectedOverlapLabels =
        Map.of(
            "closeOfTwoTypeVariables", "java.io.IOException",
            "closeOfTwoCapturedTypeVariables", "java.io.IOException",
            "closeOfTwoUnboundedCapturedTypeVariables", "java.lang.Exception",
            "closeOfClassAndTypeVariable", "java.io.IOException");
    for (Map.Entry<String, String> entry : expectedOverlapLabels.entrySet()) {
      String methodName = entry.getKey();
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      checkCloseThrowsCheckedExceptionTo(cfg, entry.getValue(), "java.lang.Exception", methodName);
    }
    // The type variable T, whose bound is the intersection type `Exception & Marker`, is checked.
    String checkedIntersectionMethodName = "closeThrowingCheckedTypeVariableWithIntersectionBound";
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, checkedIntersectionMethodName, clazz, null);
    cfg.checkInvariants();
    checkCloseThrowsCheckedExceptionTo(
        cfg, "T", "java.lang.Exception", checkedIntersectionMethodName);

    checkBackwardStoreAlongSeveralLabels(inputFile, clazz);

    // close() can throw a RuntimeException, but not the primary exception of type
    // `E extends IOException & Tagged` (in selfSuppressionIntersectionPrimary).  So only the
    // addSuppressed() calls of the copies for the unchecked exceptions (RuntimeException and Error)
    // can throw IllegalArgumentException.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionIntersectionPrimary", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkSomeAddSuppressedThrowsIllegalArgumentException(cfg);
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwTagged", "E", false);
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwTagged", "java.lang.RuntimeException", true);
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwTagged", "java.lang.Error", true);
    // Likewise, close() can throw an IntegerTaggedException, a final class that implements
    // Tag<Integer>, but not the primary exception of type `E extends IOException & Tag<String>`
    // (in selfSuppressionParameterizedPrimary).  The type arguments of Tag matter.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionParameterizedPrimary", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwStringTagged", "E", false);
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwStringTagged", "java.lang.RuntimeException", true);
    // Likewise if the exception that close() throws is a non-final class that implements
    // Tag<Integer> (in selfSuppressionParameterizedPrimaryNonFinal):  no subclass of it can
    // implement Tag<String>.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionParameterizedPrimaryNonFinal", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwStringTagged", "E", false);
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwStringTagged", "java.lang.RuntimeException", true);
    // close() can throw a StringTaggedException, a final class that implements Tag<String>, which
    // might be the primary exception (in selfSuppressionParameterizedPrimaryMatching).
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionParameterizedPrimaryMatching", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwStringTagged", "E", true);
    // Likewise if close() can throw a RawTaggedException, a final class that implements the raw
    // type Tag (in selfSuppressionRawPrimary):  it is assignable to Tag<String> by an unchecked
    // conversion.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionRawPrimary", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwStringTagged", "E", true);
    // The same distinctions apply if the type argument of Tag is a wildcard, `? extends Number`.
    // close() cannot throw the primary exception if it throws only a StringTaggedException (in
    // selfSuppressionWildcardPrimary), but it can if it throws an IntegerTaggedException (in
    // selfSuppressionWildcardPrimaryMatching) or a RawTaggedException (in
    // selfSuppressionRawWildcardPrimary).
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionWildcardPrimary", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwNumberTagged", "E", false);
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwNumberTagged", "java.lang.RuntimeException", true);
    for (String methodName :
        List.of("selfSuppressionWildcardPrimaryMatching", "selfSuppressionRawWildcardPrimary")) {
      cfg =
          CFGVisualizeLauncher.generateMethodCFG(
              inputFile, methodName, clazz, /* analysis= */ null);
      cfg.checkInvariants();
      checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwNumberTagged", "E", true);
    }
    // Likewise if the exception that close() throws is not final:  no subclass of a class that
    // implements Tag<String> is a Tag<? extends Number> or a Tag<? super Integer>.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionWildcardPrimaryNonFinal", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwNumberTagged", "E", false);
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwNumberTagged", "java.lang.RuntimeException", true);
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSuperWildcardPrimaryNonFinal", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwSuperIntegerTagged", "E", false);
    for (String methodName :
        List.of(
            "selfSuppressionWildcardPrimaryNonFinalMatching",
            "selfSuppressionRawWildcardPrimaryNonFinal")) {
      cfg =
          CFGVisualizeLauncher.generateMethodCFG(
              inputFile, methodName, clazz, /* analysis= */ null);
      cfg.checkInvariants();
      checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwNumberTagged", "E", true);
    }
    // The primary exception is the result of an unchecked cast to `IOException & Tag<String>`.  The
    // cast does not check the type argument of Tag, so close() can throw the primary exception if
    // it
    // throws an exception that implements Tag<Integer>, or any IOException.
    for (String methodName :
        List.of(
            "selfSuppressionCastPrimary",
            "selfSuppressionCastPrimaryNonFinal",
            "selfSuppressionCastPrimaryIOException")) {
      cfg =
          CFGVisualizeLauncher.generateMethodCFG(
              inputFile, methodName, clazz, /* analysis= */ null);
      cfg.checkInvariants();
      checkAddSuppressedForThrowStatement(cfg, methodName, true);
    }
    // The cast does check that the primary exception is a Tag, which an UntaggedException is not.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionCastPrimaryUntagged", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedForThrowStatement(cfg, "selfSuppressionCastPrimaryUntagged", false);
    // close() can throw a SealedCloseException, which is not final, but whose only permitted
    // subclass is a final class that does not implement Tagged (in selfSuppressionSealedClose).  So
    // close() cannot throw the primary exception of type `E extends IOException & Tagged`.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSealedClose", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwTagged", "E", false);
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwTagged", "java.lang.RuntimeException", true);
    // A permitted subclass of the sealed SealedTag replaces SealedTag<String> only if it might be a
    // SealedTag<String> (in selfSuppressionSealedParameterized).  The permitted subclass that is an
    // OpenFailureException is a SealedTag<Integer>, so close() cannot throw the primary exception.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSealedParameterized", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwStringSealedTag", "E", false);
    // Likewise if several paths lead through the sealed hierarchy to each final class (in
    // selfSuppressionSealedDiamond).
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSealedDiamond", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwSealedRoot", "E", false);
    // One of those final classes is a subclass of the exception that close() can throw (in
    // selfSuppressionSealedDiamondMatching).
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSealedDiamondMatching", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwSealedRoot", "E", true);
    // close() cannot throw the primary exception if no single class satisfies all the bounds of E
    // and is an exception that close() can throw, even if some permitted subclass of a sealed type
    // satisfies each bound.  The sealed type is in the throws clause (in
    // selfSuppressionSealedSplit) or is a bound of E (in selfSuppressionSealedSplitBound).
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSealedSplit", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwLeftRight", "E", false);
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwLeftRight", "java.lang.RuntimeException", true);
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSealedSplitBound", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwSplitLeft", "E", false);
    // Likewise if the permitted subclass is generic and extends Tag<Integer>, but close() throws a
    // non-generic class that implements Tag<String> (in selfSuppressionSealedGenericNonFinal).
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSealedGenericNonFinal", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwGenericRoot", "E", false);
    // It can if close() throws any IOException and a bound of E is Tag<String> (in
    // selfSuppressionSealedGeneric):  a class that implements the raw type of the permitted
    // subclass is assignable to Tag<String> by an unchecked conversion.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSealedGeneric", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwGenericRootStringTagged", "E", true);
    // It can if the bound of E is Tag<Integer> (in selfSuppressionSealedGenericMatching).
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSealedGenericMatching", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwGenericRootIntegerTagged", "E", true);
    // It can if one permitted subclass satisfies all the bounds (in selfSuppressionSealedJoint).
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionSealedJoint", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(cfg, "throwLeftRight", "E", true);
    // The throws clause of close() is `E extends IOException & Tagged` (in
    // selfSuppressionIntersectionBound), but an override that javac accepts with an unchecked
    // warning might throw any IOException, such as the UntaggedException that the try block throws.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionIntersectionBound", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwUntagged", "Test.UntaggedException", true);
    // Likewise if the class that declares close() is final (in selfSuppressionFinalResource):  the
    // body of close() might call a method that has such an override.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionFinalResource", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwUntagged", "Test.UntaggedException", true);
    // The resource has an intersection type whose bounds declare close() with different throws
    // clauses.  The close() method that runs overrides both, so it might throw the primary
    // FileNotFoundException only if both throws clauses permit it.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionIntersectionResource", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwFileNotFound", "java.io.FileNotFoundException", false);
    // Likewise if a bound that declares close() is not a subtype of AutoCloseable.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile,
            "selfSuppressionIntersectionResourceNotAutoCloseableBound",
            clazz,
            /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwFileNotFound", "java.io.FileNotFoundException", false);
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionIntersectionResourceMatching", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwFileNotFound", "java.io.FileNotFoundException", true);
    // After the budget for extra exceptional copies of finally blocks is used up (in
    // selfSuppressionAfterBudgetIsUsedUp), the copy of the synthetic finally block for the
    // exception type that close() might throw still has the self-suppression edge, and the copy
    // for the other type still lacks it.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "selfSuppressionAfterBudgetIsUsedUp", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    copyEnds = exceptionalCopyEnds(cfg);
    if (copyEnds.size() != 1) {
      throw new Error(
          "Expected the budget to be used up, with 1 shared exceptional copy, found "
              + copyEnds.size());
    }
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwSelfSuppressed", "Test.SelfSuppressedException", true);
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, "throwOtherPrimary", "Test.OtherPrimaryException", false);

    // When a union type is thrown, each of its alternatives goes through the try frames on its
    // own, so an alternative that a catch block catches does not reach an enclosing finally block.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "rethrowUnionPartlyCaught", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    Set<String> escaping = typesToExceptionalExit(cfg);
    if (!escaping.contains("Test.ExceptionB") || escaping.contains("Test.ExceptionA")) {
      throw new Error(
          "Expected Test.ExceptionB but not Test.ExceptionA to reach the exceptional exit, found "
              + escaping);
    }

    // In an enhanced for loop over an Iterable<Integer>, next() returns Integer, so the assignment
    // to an int loop variable unboxes it by calling intValue().  That holds even if iterator()
    // returns a type variable, if the element type is a wildcard such as `? extends Integer`, and
    // if the element type is a wildcard such as `? extends N` where N is a type variable whose
    // upper bound is Integer, and if iterator() returns a raw Iterator and the element type is the
    // capture of a wildcard whose type parameter's upper bound is Integer or `Integer &
    // Serializable`.
    for (String methodName :
        List.of(
            "enhancedForUnboxing",
            "enhancedForUnboxingIteratorTypeVariable",
            "enhancedForUnboxingWildcard",
            "enhancedForUnboxingTypeVariableWildcard",
            "enhancedForUnboxingRawIterator",
            "enhancedForUnboxingRawIteratorTypeVariable",
            "enhancedForUnboxingRawIteratorIntersectionBound")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      if (!hasUnboxedNextAssignment(cfg, "x")) {
        throw new Error(
            "Expected the enhanced for loop in "
                + methodName
                + " to assign to x the result of calling intValue() on the result of next()");
      }
    }
    // In enhancedForUnboxingWildcard and enhancedForUnboxingTypeVariableWildcard, the loop variable
    // is a long, so the loop widens the unboxed element to long.  The receiver of intValue() is the
    // result of next(), whose type is the upper bound of the wildcard.
    for (Map.Entry<String, String> methodAndReceiverType :
        Map.of(
                "enhancedForUnboxingWildcard", "java.lang.Integer",
                "enhancedForUnboxingTypeVariableWildcard", "N")
            .entrySet()) {
      String methodName = methodAndReceiverType.getKey();
      String receiverType = methodAndReceiverType.getValue();
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      if (!hasWidenedIntValueAssignment(cfg, "x", TypeKind.LONG, receiverType)) {
        throw new Error(
            "Expected the enhanced for loop in "
                + methodName
                + " to assign to x the widening to long of an intValue() call on a "
                + receiverType);
      }
    }

    // In an enhanced for loop whose loop variable has the type N, a type variable whose upper
    // bound is Integer, the loop does not unbox the element.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "enhancedForTypeVariableWildcard", clazz, null);
    cfg.checkInvariants();
    if (hasMethodAccess(cfg, "intValue")) {
      throw new Error(
          "Expected the enhanced for loop in enhancedForTypeVariableWildcard not to call"
              + " intValue()");
    }
    List<String> typeVariableNextTypes = invocationTypes(cfg, "next");
    if (!typeVariableNextTypes.equals(List.of("N"))) {
      throw new Error(
          "Expected the enhanced for loop in enhancedForTypeVariableWildcard to call next() once"
              + " with type N, found "
              + typeVariableNextTypes);
    }

    // In an enhanced for loop over an iterable whose element type is a wildcard with a lower bound
    // or no bound, next() returns the upper bound of the type parameter, not the lower bound.
    for (String methodName : List.of("enhancedForSuperWildcard", "enhancedForUnboundedWildcard")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      List<String> nextTypes = invocationTypes(cfg, "next");
      if (!nextTypes.equals(List.of("java.lang.Number"))) {
        throw new Error(
            "Expected the enhanced for loop in "
                + methodName
                + " to call next() once with type java.lang.Number, found "
                + nextTypes);
      }
    }

    // In an enhanced for loop over a raw iterable whose iterator() returns a type variable whose
    // erasure is not an Iterator, the loop's iterator has the raw type Iterator, so next() returns
    // Object.
    for (String methodName :
        List.of(
            "enhancedForErasedIteratorNotIterator",
            "enhancedForErasedIteratorNotIteratorMultiCatch")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      List<String> nextTypes = invocationTypes(cfg, "next");
      if (!nextTypes.equals(List.of("java.lang.Object"))) {
        throw new Error(
            "Expected the enhanced for loop in "
                + methodName
                + " to call next() once with type java.lang.Object, found "
                + nextTypes);
      }
    }

    // An infinite loop that evaluates no expression is a single empty block whose successor is
    // itself, no matter how many empty blocks the loop's statements create.
    for (String methodName :
        List.of(
            "emptyInfiniteLoop",
            "continueInfiniteLoop",
            "nestedContinueInfiniteLoop",
            "continueInfiniteLoopAfterIf")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      List<Block> emptyBlocks = emptyRegularBlocks(cfg);
      if (emptyBlocks.size() != 1) {
        throw new Error(
            "Expected 1 empty block in " + methodName + ", found " + emptyBlocks.size());
      }
      Block loop = emptyBlocks.get(0);
      if (!loop.getSuccessors().equals(Set.of(loop))) {
        throw new Error(
            "Expected the empty block in "
                + methodName
                + " to be its own successor, found "
                + loop.getSuccessors());
      }
    }
  }

  /**
   * Returns the regular blocks of {@code cfg} that contain no node.
   *
   * @param cfg a control flow graph
   * @return the regular blocks of {@code cfg} that contain no node
   */
  private static List<Block> emptyRegularBlocks(ControlFlowGraph cfg) {
    List<Block> result = new ArrayList<>();
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof RegularBlock && block.getNodes().isEmpty()) {
        result.add(block);
      }
    }
    return result;
  }

  /**
   * Returns the exceptional successors of the given block for {@code NullPointerException}.
   *
   * @param block a block
   * @return the exceptional successors of {@code block} for {@code NullPointerException}; empty if
   *     it has no such edge
   */
  private static Set<Block> nullPointerExceptionSuccessors(ExceptionBlock block) {
    Set<Block> result = new HashSet<>();
    for (Map.Entry<TypeMirror, Set<Block>> entry : block.getExceptionalSuccessors().entrySet()) {
      if (entry.getKey().toString().equals("java.lang.NullPointerException")) {
        result.addAll(entry.getValue());
      }
    }
    return result;
  }

  /**
   * Returns the block of {@code cfg} that contains the access of the method named {@code
   * methodName}.
   *
   * @param cfg a control flow graph
   * @param methodName the simple name of a method, such as "mark" or "<init>"
   * @return the block of {@code cfg} that contains the access of the method named {@code
   *     methodName}
   * @throws Error if {@code cfg} has no such access
   */
  private static Block blockWithMethodAccess(ControlFlowGraph cfg, String methodName) {
    for (Block block : cfg.getAllBlocks()) {
      for (Node node : block.getNodes()) {
        if (node instanceof MethodAccessNode access
            && access.getMethod().getSimpleName().contentEquals(methodName)) {
          return block;
        }
      }
    }
    throw new Error("No access of method " + methodName);
  }

  /**
   * Returns true if a path of successor edges leads from {@code from} to {@code to}.
   *
   * @param from a block
   * @param to a block
   * @return true if a path of successor edges leads from {@code from} to {@code to}
   */
  private static boolean isReachable(Block from, Block to) {
    Set<Block> visited = new HashSet<>();
    List<Block> worklist = new ArrayList<>();
    worklist.add(from);
    while (!worklist.isEmpty()) {
      Block block = worklist.remove(worklist.size() - 1);
      if (block == to) {
        return true;
      }
      if (visited.add(block)) {
        worklist.addAll(block.getSuccessors());
      }
    }
    return false;
  }

  /**
   * Returns true if {@code cfg} contains an assignment to the variable {@code varName} of a call to
   * {@code intValue()} whose receiver is the result of a call to {@code next()}, or of a widening
   * conversion of such a call.
   *
   * @param cfg a control flow graph
   * @param varName the name of the assigned variable
   * @return true if {@code cfg} contains the described assignment
   */
  private static boolean hasUnboxedNextAssignment(ControlFlowGraph cfg, String varName) {
    for (Node node : cfg.getAllNodes()) {
      if (node instanceof AssignmentNode assignment
          && assignment.getTarget() instanceof LocalVariableNode target
          && target.getName().equals(varName)) {
        Node expression = assignment.getExpression();
        if (expression instanceof WideningConversionNode widening) {
          expression = widening.getOperand();
        }
        if (isIntValueOfNext(expression)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns true if {@code node} is a call to {@code intValue()} that returns an int and whose
   * receiver is the result of a call to {@code next()}.
   *
   * @param node a node
   * @return true if {@code node} is a call to {@code intValue()} on the result of {@code next()}
   */
  private static boolean isIntValueOfNext(Node node) {
    return node instanceof MethodInvocationNode invocation
        && invocation.getTarget().getMethod().getSimpleName().contentEquals("intValue")
        && invocation.getType().getKind() == TypeKind.INT
        && invocation.getTarget().getReceiver() instanceof MethodInvocationNode receiver
        && receiver.getTarget().getMethod().getSimpleName().contentEquals("next");
  }

  /**
   * Returns true if {@code cfg} contains an assignment to the variable {@code varName} of a
   * widening conversion to {@code widenedKind} of a call to {@code intValue()} whose receiver is
   * the result of a call to {@code next()} and has the type {@code receiverType}.
   *
   * @param cfg a control flow graph
   * @param varName the name of the assigned variable
   * @param widenedKind the kind of the type that the unboxed value is widened to
   * @param receiverType the type of the receiver of {@code intValue()}, such as "java.lang.Integer"
   *     or the name of a type variable such as "N"
   * @return true if {@code cfg} contains the described assignment
   */
  private static boolean hasWidenedIntValueAssignment(
      ControlFlowGraph cfg, String varName, TypeKind widenedKind, String receiverType) {
    for (Node node : cfg.getAllNodes()) {
      if (node instanceof AssignmentNode assignment
          && assignment.getTarget() instanceof LocalVariableNode target
          && target.getName().equals(varName)
          && assignment.getExpression() instanceof WideningConversionNode widening
          && widening.getType().getKind() == widenedKind
          && isIntValueOfNext(widening.getOperand())
          && ((MethodInvocationNode) widening.getOperand())
              .getTarget()
              .getReceiver()
              .getType()
              .toString()
              .equals(receiverType)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the types of the calls in {@code cfg} to a method named {@code methodName}, in the
   * order that {@link ControlFlowGraph#getAllNodes} returns them.
   *
   * @param cfg a control flow graph
   * @param methodName the simple name of a method, such as "next"
   * @return the types, such as "java.lang.Number", of the calls in {@code cfg} to a method named
   *     {@code methodName}
   */
  private static List<String> invocationTypes(ControlFlowGraph cfg, String methodName) {
    List<String> result = new ArrayList<>();
    for (Node node : cfg.getAllNodes()) {
      if (node instanceof MethodInvocationNode invocation
          && invocation.getTarget().getMethod().getSimpleName().contentEquals(methodName)) {
        result.add(invocation.getType().toString());
      }
    }
    return result;
  }

  /**
   * Throws an Error unless {@code cfg} contains one boxing conversion and one unboxing conversion,
   * and each of them has the same {@link JavaExpression} as a node that is like it but has no tree,
   * as a custom CFG might contain.
   *
   * @param cfg a control flow graph
   */
  private static void checkTreelessConversions(ControlFlowGraph cfg) {
    int numBoxing = 0;
    int numUnboxing = 0;
    for (Block block : cfg.getAllBlocks()) {
      for (Node node : block.getNodes()) {
        if (!(node instanceof MethodInvocationNode call)
            || !(call.isBoxing() || call.isUnboxing())) {
          continue;
        }
        if (call.isBoxing()) {
          numBoxing++;
        } else {
          numUnboxing++;
        }
        MethodInvocationNode treeless =
            new MethodInvocationNode(
                null,
                call.getTarget(),
                call.getArguments(),
                call.getTreePath(),
                call.isBoxing() ? BoxingConversion.BOXING : BoxingConversion.UNBOXING);
        JavaExpression expected = JavaExpression.fromNode(call);
        JavaExpression actual = JavaExpression.fromNode(treeless);
        if (!(expected instanceof MethodCall) || !expected.equals(actual)) {
          throw new Error("Expected the method call " + expected + ", found " + actual);
        }
      }
    }
    if (numBoxing != 1 || numUnboxing != 1) {
      throw new Error(
          "Expected 1 boxing and 1 unboxing conversion, found "
              + numBoxing
              + " and "
              + numUnboxing);
    }
  }

  /**
   * Throws an Error unless some call to {@code close()} in {@code cfg} has an exceptional edge for
   * a checked exception, every such edge leads only to the catch block for {@code catchTypeName},
   * and the label of every such edge is {@code expectedLabel}. So an edge labeled by a supertype of
   * {@code expectedLabel}, such as {@code java.lang.Exception}, does not satisfy this method, even
   * though it reaches the catch block for {@code catchTypeName}.
   *
   * @param cfg a control flow graph
   * @param expectedLabel the expected label of every checked exceptional edge of a call to {@code
   *     close()}, such as {@code "java.io.IOException"} or the name of a type variable
   * @param catchTypeName the name of the type that the catch block catches, such as {@code
   *     "java.io.IOException"}
   * @param methodName the name of the method whose control flow graph is {@code cfg}; used for
   *     diagnostics
   */
  private static void checkCloseThrowsCheckedExceptionTo(
      ControlFlowGraph cfg, String expectedLabel, String catchTypeName, String methodName) {
    // True if some call to close() has an exceptional edge for a checked exception.
    boolean hasCheckedEdge = false;
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MethodInvocationNode call
          && call.getTarget().getMethod().getSimpleName().contentEquals("close")) {
        for (Map.Entry<TypeMirror, Set<Block>> entry :
            exceptionBlock.getExceptionalSuccessors().entrySet()) {
          TypeMirror thrownType = entry.getKey();
          if (isUnchecked(thrownType)) {
            continue;
          }
          if (!expectedLabel.equals(thrownType.toString())) {
            throw new Error(
                "Expected close() in "
                    + methodName
                    + " to throw only the checked exception "
                    + expectedLabel
                    + ", found "
                    + thrownType);
          }
          // The catch block handles every exception that the checked edge represents, so the edge
          // has no other successor, such as the exceptional exit.
          Set<Block> successors = entry.getValue();
          if (successors.size() != 1
              || !catchTypeName.equals(catchTypeName(successors.iterator().next()))) {
            throw new Error(
                "Expected the "
                    + thrownType
                    + " edge of close() in "
                    + methodName
                    + " to lead only to the catch block for "
                    + catchTypeName
                    + ", found "
                    + successors);
          }
          hasCheckedEdge = true;
        }
      }
    }
    if (hasCheckedEdge) {
      return;
    }
    throw new Error(
        "Expected close() in "
            + methodName
            + " to throw a checked exception to the catch block for "
            + catchTypeName);
  }

  /**
   * Throws an Error unless the checked exceptional edges of the calls to {@code close()} in {@code
   * cfg} are labeled by exactly the types in {@code expectedLabels}, and each such edge leads only
   * to the catch block for its label.
   *
   * @param cfg a control flow graph
   * @param expectedLabels the expected labels of the checked exceptional edges of the calls to
   *     {@code close()}, such as {@code "java.io.IOException"}
   * @param methodName the name of the method whose control flow graph is {@code cfg}; used for
   *     diagnostics
   */
  private static void checkCloseThrowsEachCheckedExceptionToItsCatchBlock(
      ControlFlowGraph cfg, Set<String> expectedLabels, String methodName) {
    Set<String> labels = new HashSet<>();
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MethodInvocationNode call
          && call.getTarget().getMethod().getSimpleName().contentEquals("close")) {
        for (Map.Entry<TypeMirror, Set<Block>> entry :
            exceptionBlock.getExceptionalSuccessors().entrySet()) {
          TypeMirror thrownType = entry.getKey();
          if (isUnchecked(thrownType)) {
            continue;
          }
          String label = thrownType.toString();
          labels.add(label);
          Set<Block> successors = entry.getValue();
          if (successors.size() != 1
              || !label.equals(catchTypeName(successors.iterator().next()))) {
            throw new Error(
                "Expected the "
                    + label
                    + " edge of close() in "
                    + methodName
                    + " to lead only to its catch block, found "
                    + successors);
          }
        }
      }
    }
    if (!labels.equals(expectedLabels)) {
      throw new Error(
          "Expected close() in "
              + methodName
              + " to throw the checked exceptions "
              + expectedLabels
              + ", found "
              + labels);
    }
  }

  /**
   * Returns true if {@code type} is an unchecked exception type: a subtype of {@code
   * RuntimeException} or {@code Error}. A type variable is unchecked if its upper bound is, and an
   * intersection type is unchecked if any of its bounds is, as for the bound of {@code T extends
   * RuntimeException & Marker}.
   *
   * @param type an exception type, such as the label of an exceptional edge
   * @return true if {@code type} is a subtype of {@code RuntimeException} or {@code Error}
   */
  private static boolean isUnchecked(TypeMirror type) {
    while (type.getKind() == TypeKind.TYPEVAR) {
      type = ((TypeVariable) type).getUpperBound();
    }
    if (type.getKind() == TypeKind.INTERSECTION) {
      for (TypeMirror bound : ((IntersectionType) type).getBounds()) {
        if (isUnchecked(bound)) {
          return true;
        }
      }
      return false;
    }
    while (type.getKind() == TypeKind.DECLARED) {
      TypeElement element = (TypeElement) ((DeclaredType) type).asElement();
      String name = element.getQualifiedName().toString();
      if (name.equals("java.lang.RuntimeException") || name.equals("java.lang.Error")) {
        return true;
      }
      type = element.getSuperclass();
    }
    return false;
  }

  /**
   * Throws an Error unless {@code cfg} contains a call to {@code close()} and no such call has an
   * exceptional successor for a checked exception.
   *
   * @param cfg a control flow graph
   */
  private static void checkCloseThrowsNoCheckedException(ControlFlowGraph cfg) {
    int numCloseCalls = 0;
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MethodInvocationNode call
          && call.getTarget().getMethod().getSimpleName().contentEquals("close")) {
        numCloseCalls++;
        for (TypeMirror thrownType : exceptionBlock.getExceptionalSuccessors().keySet()) {
          if (!isUnchecked(thrownType)) {
            throw new Error("Expected no checked exception from close(), found " + thrownType);
          }
        }
      }
    }
    if (numCloseCalls == 0) {
      throw new Error("Expected a call to close()");
    }
  }

  /**
   * Throws an Error unless {@code cfg} contains a call to {@code close()} and every such call has
   * an exceptional successor labeled {@code label}.
   *
   * @param cfg a control flow graph
   * @param label the expected label, such as "java.lang.IllegalStateException"
   */
  private static void checkEveryCloseThrows(ControlFlowGraph cfg, String label) {
    int numCloseCalls = 0;
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MethodInvocationNode call
          && call.getTarget().getMethod().getSimpleName().contentEquals("close")) {
        numCloseCalls++;
        boolean found = false;
        for (TypeMirror thrownType : exceptionBlock.getExceptionalSuccessors().keySet()) {
          if (thrownType.toString().equals(label)) {
            found = true;
          }
        }
        if (!found) {
          throw new Error(
              "Expected close() to throw "
                  + label
                  + ", found "
                  + exceptionBlock.getExceptionalSuccessors().keySet());
        }
      }
    }
    if (numCloseCalls == 0) {
      throw new Error("Expected a call to close()");
    }
  }

  /**
   * Throws an Error unless {@code cfg} contains an {@link AddSuppressedMarkerNode} that has an
   * {@code IllegalArgumentException} edge and one that does not.
   *
   * @param cfg a control flow graph
   */
  private static void checkSomeAddSuppressedThrowsIllegalArgumentException(ControlFlowGraph cfg) {
    int numWithEdge = 0;
    int numWithoutEdge = 0;
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof AddSuppressedMarkerNode) {
        boolean hasEdge = false;
        for (TypeMirror thrownType : exceptionBlock.getExceptionalSuccessors().keySet()) {
          if (thrownType.toString().equals("java.lang.IllegalArgumentException")) {
            hasEdge = true;
          }
        }
        if (hasEdge) {
          numWithEdge++;
        } else {
          numWithoutEdge++;
        }
      }
    }
    if (numWithEdge == 0 || numWithoutEdge == 0) {
      throw new Error(
          "Expected addSuppressed() calls with and without an IllegalArgumentException edge, found "
              + numWithEdge
              + " with and "
              + numWithoutEdge
              + " without");
    }
  }

  /**
   * Throws an Error unless the {@link AddSuppressedMarkerNode}s that the primary exception reaches
   * all have, or all lack, an {@code IllegalArgumentException} edge, and the normal successor of
   * each of them leads to the rethrow of the primary exception. The primary exception is the one
   * that the call of the method named {@code methodName} throws along its exceptional edges labeled
   * {@code primaryLabel}, which lead to a copy of the synthetic finally block of a
   * try-with-resources statement. If the method being analyzed has a catch block for {@code
   * IllegalArgumentException}, then each {@code IllegalArgumentException} edge must lead only to
   * that catch block; otherwise, only to the exceptional exit.
   *
   * @param cfg a control flow graph that contains exactly one call of the method
   * @param methodName the simple name of the method whose call throws the primary exception
   * @param primaryLabel the label of the exceptional edges of the call
   * @param expectEdge true if every {@code AddSuppressedMarkerNode} that the primary exception
   *     reaches must have an {@code IllegalArgumentException} edge, false if none may
   */
  private static void checkAddSuppressedThrowsIllegalArgumentException(
      ControlFlowGraph cfg, String methodName, String primaryLabel, boolean expectEdge) {
    Set<Block> start = new HashSet<>();
    for (Map.Entry<TypeMirror, Set<Block>> entry :
        callBlock(cfg, methodName).getExceptionalSuccessors().entrySet()) {
      if (entry.getKey().toString().equals(primaryLabel)) {
        start.addAll(entry.getValue());
      }
    }
    if (start.isEmpty()) {
      throw new Error("Expected an edge labeled " + primaryLabel + " from " + methodName + "()");
    }
    checkAddSuppressedThrowsIllegalArgumentException(cfg, start, primaryLabel, expectEdge);
  }

  /**
   * Like {@link #checkAddSuppressedThrowsIllegalArgumentException(ControlFlowGraph, String, String,
   * boolean)}, but the primary exception is the one that a {@code throw} statement throws. If the
   * thrown expression might be null, then the {@code throw} statement also has a {@code
   * NullPointerException} edge, which this method ignores.
   *
   * @param cfg a control flow graph that contains exactly one {@code throw} statement
   * @param methodName the simple name of the method that {@code cfg} represents
   * @param expectEdge true if every {@code AddSuppressedMarkerNode} that the primary exception
   *     reaches must have an {@code IllegalArgumentException} edge, false if none may
   */
  private static void checkAddSuppressedForThrowStatement(
      ControlFlowGraph cfg, String methodName, boolean expectEdge) {
    List<ExceptionBlock> throwBlocks = new ArrayList<>();
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof ThrowNode) {
        throwBlocks.add(exceptionBlock);
      }
    }
    if (throwBlocks.size() != 1) {
      throw new Error(
          "Expected 1 throw statement in " + methodName + ", found " + throwBlocks.size());
    }
    List<Map.Entry<TypeMirror, Set<Block>>> successors = new ArrayList<>();
    for (Map.Entry<TypeMirror, Set<Block>> entry :
        throwBlocks.get(0).getExceptionalSuccessors().entrySet()) {
      if (!entry.getKey().toString().equals("java.lang.NullPointerException")) {
        successors.add(entry);
      }
    }
    if (successors.size() != 1) {
      throw new Error(
          "Expected 1 exceptional edge label other than NullPointerException in "
              + methodName
              + ", found "
              + successors);
    }
    Map.Entry<TypeMirror, Set<Block>> successor = successors.get(0);
    checkAddSuppressedThrowsIllegalArgumentException(
        cfg, successor.getValue(), successor.getKey().toString(), expectEdge);
  }

  /**
   * Implements {@link #checkAddSuppressedThrowsIllegalArgumentException(ControlFlowGraph, String,
   * String, boolean)}, given the successors of the edges along which the primary exception
   * propagates.
   *
   * @param cfg a control flow graph
   * @param start the blocks to which the primary exception propagates
   * @param primaryLabel the type of the primary exception
   * @param expectEdge true if every {@code AddSuppressedMarkerNode} that the primary exception
   *     reaches must have an {@code IllegalArgumentException} edge, false if none may
   */
  private static void checkAddSuppressedThrowsIllegalArgumentException(
      ControlFlowGraph cfg, Set<Block> start, String primaryLabel, boolean expectEdge) {
    // Find the addSuppressed() calls of the copy, without searching beyond them.
    Set<Block> visited = new HashSet<>();
    Deque<Block> worklist = new ArrayDeque<>(start);
    List<ExceptionBlock> addSuppressedBlocks = new ArrayList<>();
    while (!worklist.isEmpty()) {
      Block block = worklist.pop();
      if (!visited.add(block)) {
        continue;
      }
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof AddSuppressedMarkerNode) {
        addSuppressedBlocks.add(exceptionBlock);
        continue;
      }
      // For an ExceptionBlock, this includes the exceptional successors.
      worklist.addAll(block.getSuccessors());
    }
    if (addSuppressedBlocks.isEmpty()) {
      throw new Error("Expected " + primaryLabel + " to reach an addSuppressed() call");
    }
    Block illegalArgumentHandler = cfg.getExceptionalExitBlock();
    for (Block block : cfg.getAllBlocks()) {
      if ("java.lang.IllegalArgumentException".equals(catchTypeName(block))) {
        illegalArgumentHandler = block;
      }
    }
    for (ExceptionBlock block : addSuppressedBlocks) {
      checkReachesRethrow(block, primaryLabel);
      boolean hasEdge = false;
      for (Map.Entry<TypeMirror, Set<Block>> entry : block.getExceptionalSuccessors().entrySet()) {
        if (entry.getKey().toString().equals("java.lang.IllegalArgumentException")) {
          hasEdge = true;
          if (!entry.getValue().equals(Set.of(illegalArgumentHandler))) {
            throw new Error(
                "Expected the IllegalArgumentException edge of the addSuppressed() call to lead"
                    + " only to "
                    + illegalArgumentHandler
                    + ", found "
                    + entry.getValue());
          }
        }
      }
      if (hasEdge != expectEdge) {
        throw new Error(
            "Expected the addSuppressed() call that "
                + primaryLabel
                + " reaches "
                + (expectEdge ? "to have" : "not to have")
                + " an IllegalArgumentException edge");
      }
    }
  }

  /**
   * Throws an Error unless the normal successor of the given {@code addSuppressed()} call leads,
   * without branching, to the end of the copy of the synthetic finally block, which rethrows the
   * primary exception.
   *
   * @param addSuppressedBlock the block of an {@link AddSuppressedMarkerNode}
   * @param primaryLabel the type of the primary exception
   */
  private static void checkReachesRethrow(ExceptionBlock addSuppressedBlock, String primaryLabel) {
    Set<Block> visited = new HashSet<>();
    @Nullable Block block = addSuppressedBlock.getSuccessor();
    while (block != null && visited.add(block)) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MarkerNode marker
          && marker.getMessage().startsWith("end of finally block for ")) {
        for (TypeMirror thrownType : exceptionBlock.getExceptionalSuccessors().keySet()) {
          if (thrownType.toString().equals(primaryLabel)) {
            return;
          }
        }
        break;
      }
      block =
          block instanceof SingleSuccessorBlock singleSuccessorBlock
              ? singleSuccessorBlock.getSuccessor()
              : null;
    }
    throw new Error(
        "Expected the normal successor of the addSuppressed() call to lead to the rethrow of "
            + primaryLabel);
  }

  /**
   * Throws an Error unless a backward analysis propagates a store along the exceptional edges from
   * a call to a catch block when it ignores some, but not all, of the labels of those edges, and
   * does not propagate it when it ignores all of them.
   *
   * <p>The analysis is a live-variable analysis of method {@code backwardStoreAlongSeveralLabels},
   * which ignores each label of an edge from the call of {@code mightThrow()} to the catch block
   * except one. Each label is retained in turn. Variable {@code y}, which the catch block reads,
   * must be live before the call. A final analysis ignores every label of those edges; then no
   * variable is live before the call.
   *
   * @param inputFile the file that contains class {@code clazz}
   * @param clazz the name of the class that declares {@code backwardStoreAlongSeveralLabels}
   */
  private static void checkBackwardStoreAlongSeveralLabels(String inputFile, String clazz) {
    String methodName = "backwardStoreAlongSeveralLabels";
    ControlFlowGraph cfg =
        CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, /* analysis= */ null);
    cfg.checkInvariants();
    List<String> labels = new ArrayList<>();
    for (Map.Entry<TypeMirror, Set<Block>> entry :
        callBlock(cfg, "mightThrow").getExceptionalSuccessors().entrySet()) {
      for (Block successor : entry.getValue()) {
        if ("java.lang.Exception".equals(catchTypeName(successor))) {
          labels.add(entry.getKey().toString());
        }
      }
    }
    if (labels.size() < 2) {
      throw new Error("Expected at least 2 edges from mightThrow() to the catch block: " + labels);
    }
    // Retain each label in turn, so that the test fails if the analysis examines only some of the
    // labels, such as the last one.
    for (String retainedLabel : labels) {
      Set<String> ignoredLabels = new HashSet<>(labels);
      ignoredLabels.remove(retainedLabel);
      LiveVarStore store =
          liveVariablesBeforeMightThrow(inputFile, clazz, methodName, ignoredLabels);
      if (store == null || !store.toString().equals("[y]")) {
        throw new Error(
            "Expected y to be live before the call of mightThrow(), when the analysis ignores "
                + ignoredLabels
                + ", found "
                + store);
      }
    }

    // If the analysis ignores every label, then it does not propagate the store along the edges,
    // and y is not live before the call.
    Set<String> allLabels = new HashSet<>(labels);
    LiveVarStore store = liveVariablesBeforeMightThrow(inputFile, clazz, methodName, allLabels);
    if (store == null || !store.toString().equals("[]")) {
      throw new Error(
          "Expected no variable to be live before the call of mightThrow(), when the analysis"
              + " ignores "
              + allLabels
              + ", found "
              + store);
    }
  }

  /**
   * Runs a live-variable analysis of the given method, which ignores the exceptional edges from the
   * call of {@code mightThrow()} with the given labels, and returns the store before that call.
   *
   * @param inputFile the file that contains class {@code clazz}
   * @param clazz the name of the class that declares the method
   * @param methodName the name of the method to analyze
   * @param ignoredLabels the labels of the exceptional edges that the analysis ignores
   * @return the store before the call of {@code mightThrow()}
   */
  private static @Nullable LiveVarStore liveVariablesBeforeMightThrow(
      String inputFile, String clazz, String methodName, Set<String> ignoredLabels) {
    BackwardAnalysisImpl<UnusedAbstractValue, LiveVarStore, LiveVarTransfer> analysis =
        new BackwardAnalysisImpl<>(new LiveVarTransfer()) {
          @Override
          protected boolean isIgnoredExceptionalEdge(Node node, TypeMirror exceptionType) {
            // Also require the node to be the call of mightThrow(), so that the check that ignores
            // every label fails if this method receives a node other than the throwing one.
            return node instanceof MethodInvocationNode call
                && call.getTarget().getMethod().getSimpleName().contentEquals("mightThrow")
                && ignoredLabels.contains(exceptionType.toString());
          }
        };
    ControlFlowGraph cfg =
        CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, analysis);
    return analysis.getResult().getStoreBefore(callBlock(cfg, "mightThrow").getNode());
  }

  /**
   * Returns the block of the call of the method named {@code methodName} in {@code cfg}.
   *
   * @param cfg a control flow graph that contains exactly one call of the method
   * @param methodName the simple name of a method, such as "mightThrow"
   * @return the block of the call of the method named {@code methodName} in {@code cfg}
   */
  private static ExceptionBlock callBlock(ControlFlowGraph cfg, String methodName) {
    @Nullable ExceptionBlock result = null;
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MethodInvocationNode call
          && call.getTarget().getMethod().getSimpleName().contentEquals(methodName)) {
        if (result != null) {
          throw new Error("Expected 1 call of " + methodName + ", found more");
        }
        result = exceptionBlock;
      }
    }
    if (result == null) {
      throw new Error("Expected a call of " + methodName);
    }
    return result;
  }

  /**
   * Returns true if {@code cfg} contains an access of a method named {@code methodName}.
   *
   * @param cfg a control flow graph
   * @param methodName the simple name of a method, such as "intValue"
   * @return true if {@code cfg} contains an access of a method named {@code methodName}
   */
  private static boolean hasMethodAccess(ControlFlowGraph cfg, String methodName) {
    for (Node node : cfg.getAllNodes()) {
      if (node instanceof MethodAccessNode methodAccess
          && methodAccess.getMethod().getSimpleName().contentEquals(methodName)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the name of each exception type for which some block of {@code cfg} has an exceptional
   * edge to the exceptional exit block of {@code cfg}. If the type of such an edge is a union type,
   * then the result contains the name of each alternative of the union type, not the name of the
   * union type itself.
   *
   * @param cfg a control flow graph
   * @return the name of each exception type, such as "java.lang.RuntimeException", for which some
   *     block of {@code cfg} has an exceptional edge to the exceptional exit block of {@code cfg}
   */
  private static Set<String> typesToExceptionalExit(ControlFlowGraph cfg) {
    Block exceptionalExit = cfg.getExceptionalExitBlock();
    Set<String> result = new HashSet<>();
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock) {
        for (Map.Entry<TypeMirror, Set<Block>> entry :
            exceptionBlock.getExceptionalSuccessors().entrySet()) {
          if (entry.getValue().contains(exceptionalExit)) {
            TypeMirror type = entry.getKey();
            if (type.getKind() == TypeKind.UNION) {
              for (TypeMirror alternative : ((UnionType) type).getAlternatives()) {
                result.add(alternative.toString());
              }
            } else {
              result.add(type.toString());
            }
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns the blocks that end the exceptional finally-block copies whose original finally block
   * assigns {@code finished}. Each such block rethrows the exceptions that its copy handles.
   *
   * @param cfg a control flow graph
   * @return the blocks whose node is the marker at the end of an exceptional finally-block copy
   *     whose original finally block assigns {@code finished}
   */
  private static List<ExceptionBlock> exceptionalCopyEnds(ControlFlowGraph cfg) {
    List<ExceptionBlock> result = new ArrayList<>();
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MarkerNode marker
          && marker.getMessage().startsWith("end of finally block for ")
          && marker.getTree() instanceof TryTree tryTree
          && tryTree.getFinallyBlock() != null
          && tryTree.getFinallyBlock().toString().contains("finished = true")) {
        result.add(exceptionBlock);
      }
    }
    return result;
  }

  /**
   * Checks that each exceptional finally-block copy whose original finally block assigns {@code
   * finished} rethrows exactly the exceptions that enter it: the labels of the exceptional edges
   * into the block that starts the copy are the labels of the exceptional edges out of the block
   * that ends it. Thus, an exception that enters a copy is rethrown to its own catch block, which
   * {@link #checkRethrowsToDistinctHandlers} checks, rather than to the catch block of another
   * exception. Also checks that each copy is a chain of blocks that does not revisit a block, and
   * that every exception that the call in the try block throws enters one of the copies and goes
   * nowhere else (see {@link #checkCallEntersOnlyCopies}).
   *
   * @param cfg a control flow graph
   * @param copyEnds the blocks that end the exceptional finally-block copies, as returned by {@link
   *     #exceptionalCopyEnds}
   * @param labelsPerCopy the number of exception types that each copy handles
   */
  private static void checkCopiesRethrowWhatEntersThem(
      ControlFlowGraph cfg, List<ExceptionBlock> copyEnds, int labelsPerCopy) {
    Set<Block> copyEndsFound = new HashSet<>();
    Set<Block> copyStarts = new HashSet<>();
    // The try statement whose finally block assigns `finished`.
    @Nullable TryTree finishedTry = null;
    for (Block copyStart : cfg.getAllBlocks()) {
      List<Node> nodes = copyStart.getNodes();
      if (nodes.isEmpty()
          || !(nodes.get(0) instanceof MarkerNode marker)
          || !marker.getMessage().startsWith("start of finally block for ")
          || !(marker.getTree() instanceof TryTree tryTree)
          || tryTree.getFinallyBlock() == null
          || !tryTree.getFinallyBlock().toString().contains("finished = true")) {
        continue;
      }
      copyStarts.add(copyStart);
      finishedTry = tryTree;
      // The finally block is straight-line code, so the copy is a chain of blocks.
      Set<Block> visited = new HashSet<>();
      @Nullable Block block = copyStart;
      while (block != null && !copyEnds.contains(block)) {
        if (!visited.add(block)) {
          throw new Error(
              "Expected the copy that starts with "
                  + copyStart
                  + " to be a chain of blocks, but it revisits "
                  + block);
        }
        block =
            block instanceof SingleSuccessorBlock singleSuccessorBlock
                ? singleSuccessorBlock.getSuccessor()
                : null;
      }
      if (!(block instanceof ExceptionBlock copyEnd)) {
        throw new Error(
            "Expected the copy that starts with " + copyStart + " to end with a rethrow");
      }
      copyEndsFound.add(copyEnd);
      Set<String> incoming = new HashSet<>();
      for (Block other : cfg.getAllBlocks()) {
        if (other instanceof ExceptionBlock exceptionBlock) {
          for (Map.Entry<TypeMirror, Set<Block>> entry :
              exceptionBlock.getExceptionalSuccessors().entrySet()) {
            if (entry.getValue().contains(copyStart)) {
              incoming.add(entry.getKey().toString());
            }
          }
        }
      }
      Set<String> outgoing = new HashSet<>();
      for (TypeMirror thrownType : copyEnd.getExceptionalSuccessors().keySet()) {
        outgoing.add(thrownType.toString());
      }
      if (!incoming.equals(outgoing) || incoming.size() != labelsPerCopy) {
        throw new Error(
            "Expected the copy that starts with "
                + copyStart
                + " to rethrow the "
                + labelsPerCopy
                + " exception types that enter it, found "
                + incoming
                + " entering and "
                + outgoing
                + " rethrown");
      }
    }
    if (!copyEndsFound.equals(new HashSet<>(copyEnds))) {
      throw new Error("Expected to find the start of each copy, found " + copyEndsFound.size());
    }
    if (finishedTry == null) {
      throw new Error("Expected a copy of the finally block that assigns finished");
    }
    checkCallEntersOnlyCopies(cfg, finishedTry, copyStarts);
  }

  /**
   * Checks that every exceptional edge of the call in the try block of {@code tryTree} leads only
   * to the start of an exceptional copy of the finally block of {@code tryTree}, and that every
   * such copy is entered by such an edge. Thus, no exception that the call throws bypasses the
   * finally block, as by an edge directly to a catch block.
   *
   * @param cfg a control flow graph
   * @param tryTree a try statement whose try block consists of a single call
   * @param copyStarts the blocks that start the exceptional copies of the finally block of {@code
   *     tryTree}
   */
  private static void checkCallEntersOnlyCopies(
      ControlFlowGraph cfg, TryTree tryTree, Set<Block> copyStarts) {
    Tree call =
        ((ExpressionStatementTree) tryTree.getBlock().getStatements().get(0)).getExpression();
    Set<Block> copiesEntered = new HashSet<>();
    int numCalls = 0;
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MethodInvocationNode invocation
          && invocation.getTree() == call) {
        numCalls++;
        for (Map.Entry<TypeMirror, Set<Block>> entry :
            exceptionBlock.getExceptionalSuccessors().entrySet()) {
          Set<Block> successors = entry.getValue();
          if (successors.size() != 1 || !copyStarts.contains(successors.iterator().next())) {
            throw new Error(
                "Expected the "
                    + entry.getKey()
                    + " edge of "
                    + call
                    + " to lead only to a copy of the finally block, found "
                    + successors);
          }
          copiesEntered.addAll(successors);
        }
      }
    }
    if (numCalls != 1) {
      throw new Error("Expected 1 node for " + call + ", found " + numCalls);
    }
    if (!copiesEntered.equals(copyStarts)) {
      throw new Error(
          "Expected "
              + call
              + " to enter each of the "
              + copyStarts.size()
              + " copies of the finally block, found "
              + copiesEntered.size());
    }
  }

  /**
   * Checks that the given blocks together rethrow exactly IOException, RuntimeException, and Error,
   * each to a different catch block, namely the one that catches that type.
   *
   * @param copyEnds the blocks that end the exceptional finally-block copies of an original finally
   *     block
   */
  private static void checkRethrowsToDistinctHandlers(List<ExceptionBlock> copyEnds) {
    Set<String> typeNames = new HashSet<>();
    Set<Block> handlers = new HashSet<>();
    int numEdges = 0;
    for (ExceptionBlock copyEnd : copyEnds) {
      for (Map.Entry<TypeMirror, Set<Block>> entry :
          copyEnd.getExceptionalSuccessors().entrySet()) {
        typeNames.add(entry.getKey().toString());
        if (entry.getValue().size() != 1) {
          throw new Error(
              "Expected 1 successor for " + entry.getKey() + ", found " + entry.getValue());
        }
        handlers.addAll(entry.getValue());
        numEdges++;
      }
    }
    Set<String> expectedTypeNames =
        Set.of("java.io.IOException", "java.lang.RuntimeException", "java.lang.Error");
    if (!typeNames.equals(expectedTypeNames) || numEdges != 3) {
      throw new Error("Expected rethrows of " + expectedTypeNames + ", found " + typeNames);
    }
    if (handlers.size() != 3) {
      throw new Error("Expected rethrows to 3 different catch blocks, found " + handlers);
    }
    for (Block handler : handlers) {
      if (handler.getType() == Block.BlockType.SPECIAL_BLOCK) {
        throw new Error("Expected rethrows to catch blocks, found " + handler);
      }
    }
    for (ExceptionBlock copyEnd : copyEnds) {
      for (Map.Entry<TypeMirror, Set<Block>> entry :
          copyEnd.getExceptionalSuccessors().entrySet()) {
        String typeName = entry.getKey().toString();
        Block handler = entry.getValue().iterator().next();
        String catchTypeName = catchTypeName(handler);
        if (!typeName.equals(catchTypeName)) {
          throw new Error(
              "Expected rethrow of " + typeName + " to its catch block, found " + handler);
        }
      }
    }
  }

  /**
   * Returns the name of the type caught by the catch block that starts with the given block.
   *
   * @param handler a block
   * @return the name of the type caught by the catch block that starts with {@code handler}, or
   *     null if {@code handler} does not start a catch block
   */
  private static @Nullable String catchTypeName(Block handler) {
    List<Node> nodes = handler.getNodes();
    if (!nodes.isEmpty()
        && nodes.get(0) instanceof CatchMarkerNode marker
        && marker.getMessage().startsWith("start of catch block for ")) {
      return marker.getCatchType().toString();
    }
    return null;
  }
}
