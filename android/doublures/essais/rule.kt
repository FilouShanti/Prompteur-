package androidx.test.rule
class GrantPermissionRule private constructor() : org.junit.rules.TestRule {
    override fun apply(base: org.junit.runners.model.Statement, description: org.junit.runner.Description) = base
    companion object { @JvmStatic fun grant(vararg permissions: String) = GrantPermissionRule() }
}
