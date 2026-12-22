package dev.lanwen.frmtr.gradle;

import javax.inject.Inject;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;

public abstract class FrmtrJavaRewrites {

    private final Property<Boolean> switchRules;

    private final Property<Boolean> lambdas;

    @Inject
    public FrmtrJavaRewrites(ObjectFactory objects) {
        switchRules = objects.property(Boolean.class).convention(false);
        lambdas = objects.property(Boolean.class).convention(false);
    }

    public void braceMultilineSwitchRules() {
        switchRules.set(true);
    }

    public void braceMultilineLambdas() {
        lambdas.set(true);
    }

    public Property<Boolean> getSwitchRulesEnabled() {
        return switchRules;
    }

    public Property<Boolean> getLambdasEnabled() {
        return lambdas;
    }
}
