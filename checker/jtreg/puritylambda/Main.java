/*
 * @test
 * @summary Test that a purity error about a lambda's body names the methods whose purity
 * annotations require the purity that the body lacks, and that each purity error appears the
 * expected number of times.
 *
 * @compile/fail/ref=LambdaPurityRequiredBy.goal -XDrawDiagnostics -processor org.checkerframework.checker.tainting.TaintingChecker -AcheckPurityAnnotations LambdaPurityRequiredBy.java
 * @compile/fail/ref=PurityErrorCount.goal -XDrawDiagnostics -processor org.checkerframework.checker.tainting.TaintingChecker -AcheckPurityAnnotations PurityErrorCount.java
 */

public class Main {}
