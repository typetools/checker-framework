package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.checkerframework.checker.resourceleak.ResourceLeakChecker;
import org.checkerframework.framework.test.CompilationResult;
import org.checkerframework.framework.test.TestConfiguration;
import org.checkerframework.framework.test.TestConfigurationBuilder;
import org.checkerframework.framework.test.TestUtilities;
import org.checkerframework.framework.test.TypecheckExecutor;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Tests the statistics that the Resource Leak Checker prints under {@code -AcountMustCall}. */
public class ResourceLeakCountMustCallTest {

  /** The directory to which whole-program inference writes its output. */
  @Rule public TemporaryFolder inferenceOutputFolder = new TemporaryFolder();

  /** A leaked JDK resource is counted as found but not as verified. */
  @Test
  public void leakedJdkResourceIsNotVerified() {
    assertCounts("CountMustCall.java", false, 1, 0);
  }

  /**
   * Each closed JDK resource is counted once as found and once as verified, though the analysis
   * processes its creation once per outgoing CFG edge and once per loop iteration.
   */
  @Test
  public void closedJdkResourceIsCountedOnce() {
    assertCounts("Closed.java", true, 2, 2);
  }

  /** A resource whose type is a type variable is counted by the erasure of the type variable. */
  @Test
  public void typeVariableIsCounted() {
    assertCounts("TypeVariable.java", true, 1, 1);
  }

  /**
   * A leaked object that is created by an expression whose type is not in the JDK is not counted,
   * even if it is assigned to a variable whose type is in the JDK.
   */
  @Test
  public void userClassIsNotCounted() {
    assertCounts("UserClassAsJdkType.java", false, 0, 0);
  }

  /** The checker counts an owning field, and does not verify it if a method overwrites it. */
  @Test
  public void overwrittenFieldIsNotVerified() {
    assertCounts("OverwrittenField.java", false, 3, 2);
  }

  /**
   * The checker does not verify an owning field if a method that reassigns it lacks a {@code
   * CreatesMustCallFor} annotation for the field's receiver.
   */
  @Test
  public void fieldReassignedWithoutCreatesMustCallForIsNotVerified() {
    assertCounts("MissingCreatesMustCallFor.java", false, 2, 1);
  }

  /**
   * The checker does not verify an owning field if a method that reassigns it has a {@code
   * CreatesMustCallFor} annotation for a different target.
   */
  @Test
  public void fieldReassignedWithIncompatibleCreatesMustCallForIsNotVerified() {
    assertCounts("IncompatibleCreatesMustCallFor.java", false, 2, 1);
  }

  /**
   * The checker counts an owning field, and does not verify it if the destructor does not close it.
   */
  @Test
  public void unclosedFieldIsNotVerified() {
    assertCounts("UnclosedField.java", false, 2, 1);
  }

  /**
   * The checker counts an owning field, and does not verify it if the destructor does not close it,
   * even if {@code -AskipUses} suppresses the diagnostic for the field.
   */
  @Test
  public void skippedUnclosedFieldIsNotVerified() {
    assertCounts("UnclosedField.java", List.of("-AskipUses=^UnclosedField$"), true, 2, 1);
  }

  /** The checker does not verify a field if its destructor's cleanup postcondition fails. */
  @Test
  public void failedDestructorPostconditionIsNotVerified() {
    assertCounts("BadDestructor.java", false, 2, 1);
  }

  /**
   * The checker does not verify a field if its destructor calls a helper method whose cleanup
   * postcondition fails.
   */
  @Test
  public void failedHelperPostconditionIsNotVerified() {
    assertCounts("FailedHelperPostcondition.java", false, 2, 1);
  }

  /**
   * The checker does not verify a field if its destructor calls, through another method, a helper
   * method in another class whose cleanup postcondition fails.
   */
  @Test
  public void indirectlyFailedHelperPostconditionIsNotVerified() {
    assertCounts("IndirectlyFailedHelperPostcondition.java", false, 2, 1);
  }

  /**
   * The checker does not verify a field if its destructor calls a constructor whose cleanup
   * postcondition fails.
   */
  @Test
  public void failedConstructorPostconditionIsNotVerified() {
    assertCounts("FailedConstructorPostcondition.java", false, 2, 1);
  }

  /**
   * A failing cleanup postcondition of a method that the destructor does not call does not affect
   * the verification of the field.
   */
  @Test
  public void uncalledFailedPostconditionDoesNotFailFieldObligation() {
    assertCounts("UncalledFailedPostcondition.java", true, 2, 2);
  }

  /**
   * A failing cleanup postcondition of a method that the destructor calls only in a lambda or an
   * anonymous class does not affect the verification of the field.
   */
  @Test
  public void failedPostconditionInLambdaDoesNotFailFieldObligation() {
    assertCounts("LambdaInDestructor.java", true, 2, 2);
  }

  /**
   * A failing cleanup postcondition of an overriding method does not affect the verification of the
   * field if the destructor calls the overridden method through {@code super}.
   */
  @Test
  public void failedPostconditionOfOverriderBypassedBySuperDoesNotFailFieldObligation() {
    assertCounts("SuperCallInDestructor.java", true, 2, 2);
  }

  /**
   * The checker does not verify a field if its destructor calls a method whose override relies on a
   * helper method whose cleanup postcondition fails.
   */
  @Test
  public void failedOverriderHelperPostconditionIsNotVerified() {
    assertCounts("FailedOverriderHelperPostcondition.java", false, 2, 1);
  }

  /**
   * The checker does not verify a field if its destructor calls a helper method whose cleanup
   * postcondition fails, even if the checker processes the helper's class before the destructor's
   * class.
   */
  @Test
  public void failedPostconditionOfEarlierHelperClassIsNotVerified() {
    assertCounts("HelperClassFirst.java", false, 2, 1);
  }

  /**
   * The checker does not verify a field if its destructor calls a method whose override in an
   * anonymous class relies on a helper method whose cleanup postcondition fails, even if the
   * checker processes the anonymous class after the helper method.
   */
  @Test
  public void failedAnonymousOverriderHelperPostconditionIsNotVerified() {
    assertCounts("AnonymousOverrider.java", false, 2, 1);
  }

  /**
   * The checker does not verify a field if its destructor passes the field to a helper method whose
   * cleanup postcondition about its parameter fails.
   */
  @Test
  public void failedParameterHelperPostconditionIsNotVerified() {
    assertCounts("FailedParameterHelperPostcondition.java", false, 2, 1);
  }

  /**
   * The checker does not verify a field if its destructor calls an interface method that a class
   * implements by inheriting a method that relies on a helper method whose cleanup postcondition
   * fails.
   */
  @Test
  public void failedInheritedImplementationHelperPostconditionIsNotVerified() {
    assertCounts("InheritedImplementation.java", false, 2, 1);
  }

  /**
   * The checker does not verify a field if an override of its class's abstract destructor does not
   * fulfill the cleanup postcondition that it inherits from the destructor.
   */
  @Test
  public void abstractDestructorOverrideIsNotVerified() {
    assertCounts("AbstractDestructorOverride.java", false, 3, 2);
  }

  /**
   * The checker does not verify a field if an override of its class's destructor does not fulfill
   * the cleanup postcondition that it inherits from the destructor.
   */
  @Test
  public void destructorOverrideIsNotVerified() {
    assertCounts("DestructorOverride.java", false, 3, 2);
  }

  /** Suppressing a failed cleanup postcondition does not verify the field. */
  @Test
  public void suppressedDestructorPostconditionIsNotVerified() {
    assertCounts("SuppressedBadDestructor.java", true, 2, 1);
  }

  /**
   * The checker does not verify a field if its destructor fails to clean up on an exceptional exit.
   */
  @Test
  public void failedExceptionalDestructorPostconditionIsNotVerified() {
    assertCounts("ExceptionalBadDestructor.java", false, 2, 1);
  }

  /** A failed promise to call an unrelated method does not invalidate verified cleanup. */
  @Test
  public void unrelatedPostconditionDoesNotFailFieldObligation() {
    assertCounts("UnrelatedPostcondition.java", false, 2, 2);
  }

  /** Independent conditional resets combine count keys without enumerating all combinations. */
  @Test(timeout = 60000)
  public void independentResetsDoNotMultiplyAnalysisStates() {
    assertCounts("IndependentResets.java", false, 32, 0);
  }

  /** A wrapper stream and the stream that it wraps are counted as one obligation. */
  @Test
  public void wrapperIsOneObligation() {
    assertCounts("Wrapper.java", false, 1, 0);
  }

  /** A wrapper is counted if the object that it wraps is not counted. */
  @Test
  public void wrapperOfUserClassIsCounted() {
    assertCounts("WrappedUserStream.java", false, 1, 0);
  }

  /**
   * The checker does not verify a field if its destructor calls a helper method whose conditional
   * cleanup postcondition fails.
   */
  @Test
  public void failedConditionalHelperPostconditionIsNotVerified() {
    assertCounts("FailedConditionalHelperPostcondition.java", false, 2, 1);
  }

  /**
   * A return statement whose boxed result cannot match a conditional postcondition's result, such
   * as {@code return false;} in a method that returns {@code Boolean}, does not make the
   * postcondition fail.
   */
  @Test
  public void boxedImpossibleConditionalHelperIsVerified() {
    assertCounts("BoxedImpossibleConditionalHelper.java", true, 2, 2);
  }

  /**
   * A return statement whose boxed result matches a conditional postcondition's result must satisfy
   * the postcondition.
   */
  @Test
  public void boxedFailedConditionalHelperIsNotVerified() {
    assertCounts("BoxedFailedConditionalHelper.java", false, 2, 1);
  }

  /**
   * If a {@code CreatesMustCallFor} method throws an exception, the obligation that it would have
   * replaced is not verified.
   */
  @Test
  public void resetThatThrowsDoesNotVerifyReplacedObligation() {
    assertCounts("ResetThrows.java", false, 2, 0);
  }

  /**
   * When a path on which a {@code CreatesMustCallFor} method replaces an obligation merges with a
   * path on which it does not, neither obligation is verified.
   */
  @Test
  public void resetOnOneBranchVerifiesNeitherObligation() {
    assertCounts("ResetOnOneBranch.java", false, 2, 0);
  }

  /**
   * A {@code CreatesMustCallFor} invocation whose target is a target of the enclosing method's
   * {@code CreatesMustCallFor} annotation is not counted, because the enclosing method's caller
   * counts it.
   */
  @Test
  public void resetOfEnclosingTargetIsNotCounted() {
    assertCounts("ResetEnclosingTarget.java", true, 1, 1);
  }

  /**
   * A wrapper is counted if the object that it wraps is not counted on some path, regardless of the
   * order in which the analysis processes the paths.
   */
  @Test
  public void wrapperAfterResetOnOneBranchIsCounted() {
    assertCounts("WrapAfterResetOnOneBranch.java", false, 2, 0);
  }

  /**
   * A wrapper is not counted on the exceptional edge of its creating invocation, where no wrapper
   * exists, so a leak of the object that it would wrap does not make the wrapper unverified.
   */
  @Test
  public void wrapperIsNotCountedOnExceptionalEdge() {
    assertCounts("WrapperThrows.java", false, 1, 1);
  }

  /**
   * A leaked resource whose type is a type variable is counted as found but not as verified, using
   * the erasure of the type variable for both counts.
   */
  @Test
  public void leakedTypeVariableIsNotVerified() {
    assertCounts("TypeVariableLeak.java", false, 1, 0);
  }

  /** A must-call-alias formal parameter that goes out of scope is counted but not verified. */
  @Test
  public void mustCallAliasOutOfScopeIsNotVerified() {
    assertCounts("MustCallAliasOutOfScope.java", false, 1, 0);
  }

  /** A resource that is created in a finally block, which the CFG duplicates, is counted once. */
  @Test
  public void createdInFinallyIsCountedOnce() {
    assertCounts("CreatedInFinally.java", true, 1, 1);
  }

  /**
   * When two Obligations come to have the same resource aliases, both of their resources can fail;
   * neither Obligation's count is lost. The Returns Receiver Checker makes the result of a method
   * that returns {@code @This} an alias of the receiver.
   */
  @Test
  public void equalObligationsKeepTheirCounts() {
    assertCounts(
        "ThisAndMustCallAlias.java",
        List.of("-A" + ResourceLeakChecker.ENABLE_RETURNS_RECEIVER),
        false,
        4,
        0);
  }

  /**
   * An obligation is not verified if the checker fails to verify it, even if {@code -AskipUses}
   * makes the checker skip the code at which it would report the failure.
   */
  @Test
  public void skippedFailureIsNotVerified() {
    assertCounts("SkipUses.java", List.of("-AskipUses=^SkipUses$"), true, 1, 0);
  }

  /** The obligations that whole-program inference tracks are not counted. */
  @Test
  public void inferenceIsNotCounted() {
    assertCounts(
        "InferenceIsNotCounted.java",
        List.of(
            "-Ainfer=ajava",
            "-AinferOutputDirectory=" + inferenceOutputFolder.getRoot(),
            "-Awarns"),
        true,
        0,
        0);
  }

  /**
   * Run the Resource Leak Checker with {@code -AcountMustCall} on the given file and check the
   * statistics that it prints.
   *
   * @param fileName a file in {@code tests/resourceleak-countmustcall}
   * @param expectNoErrors true if the checker should report no errors for the file
   * @param expectedFound the expected number of found must-call obligations
   * @param expectedVerified the expected number of verified must-call obligations
   */
  private static void assertCounts(
      String fileName, boolean expectNoErrors, int expectedFound, int expectedVerified) {
    assertCounts(fileName, List.of(), expectNoErrors, expectedFound, expectedVerified);
  }

  /**
   * Run the Resource Leak Checker with {@code -AcountMustCall} and the given options on the given
   * file and check the statistics that it prints.
   *
   * @param fileName a file in {@code tests/resourceleak-countmustcall}
   * @param options command-line options to pass in addition to {@code -AcountMustCall}
   * @param expectNoErrors true if the checker should report no errors for the file
   * @param expectedFound the expected number of found must-call obligations
   * @param expectedVerified the expected number of verified must-call obligations
   */
  private static void assertCounts(
      String fileName,
      List<String> options,
      boolean expectNoErrors,
      int expectedFound,
      int expectedVerified) {
    List<String> allOptions = new ArrayList<>(options);
    allOptions.add("-AcountMustCall");
    String testDir = "tests/resourceleak-countmustcall";
    TestConfiguration config =
        TestConfigurationBuilder.buildDefaultConfiguration(
            testDir,
            new File(testDir, fileName),
            ResourceLeakChecker.class,
            allOptions,
            TestUtilities.getShouldEmitDebugInfo());
    CompilationResult result = new TypecheckExecutor().compile(config);
    List<String> messages =
        result.getDiagnostics().stream().map(d -> d.getMessage(Locale.ROOT)).toList();
    Assert.assertEquals("Messages: " + messages, expectNoErrors, result.compiledWithoutError());
    int found = countFromMessage(messages, "Found (\\d+) must call obligation");
    int verified = countFromMessage(messages, "Successfully verified (\\d+) must call obligation");
    Assert.assertEquals("Found; messages: " + messages, expectedFound, found);
    Assert.assertEquals("Verified; messages: " + messages, expectedVerified, verified);
  }

  /**
   * Returns the number in the first message that the given regular expression matches.
   *
   * @param messages diagnostic messages
   * @param regex a regular expression whose first group matches a number
   * @return the number that the first group of {@code regex} matches in the first message that
   *     {@code regex} matches
   */
  private static int countFromMessage(List<String> messages, String regex) {
    Pattern pattern = Pattern.compile(regex);
    for (String message : messages) {
      Matcher m = pattern.matcher(message);
      if (m.find()) {
        return Integer.parseInt(m.group(1));
      }
    }
    throw new AssertionError("No message matches " + regex + "; messages: " + messages);
  }
}
