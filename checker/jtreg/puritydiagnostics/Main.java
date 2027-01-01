/*
 * @test
 * @summary Test that a purity diagnostic is issued once, not once per checker of a compound
 * checker.  Every checker of a compound checker checks purity independently.  The Nullness Checker
 * is a compound checker whose checkers use different qualifiers, and the Internationalization
 * Checker is an aggregate checker.  Also test that different purity errors at the same tree are all
 * issued.
 *
 * @compile/fail/ref=PurityDiagnostics.goal -XDrawDiagnostics -processor org.checkerframework.checker.nullness.NullnessChecker -AcheckPurityAnnotations PurityDiagnostics.java
 * @compile/fail/ref=PurityDiagnostics.goal -XDrawDiagnostics -processor org.checkerframework.checker.i18n.I18nChecker -AcheckPurityAnnotations PurityDiagnostics.java
 * @compile/ref=PuritySuggestions.goal -XDrawDiagnostics -processor org.checkerframework.checker.nullness.NullnessChecker -AsuggestPureMethods PuritySuggestions.java
 * @compile/fail/ref=PurityInheritedOverloads.goal -XDrawDiagnostics -processor org.checkerframework.checker.nullness.NullnessChecker -AcheckPurityAnnotations PurityInheritedOverloads.java
 */

public class Main {}
