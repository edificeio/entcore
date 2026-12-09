package org.entcore.timeline.util;

import io.edifice.timeline.v1.RegisterNotificationBatchRequest;
import io.edifice.timeline.v1.RegisterNotificationRequest;
import io.edifice.timeline.v1.RegisterTimelineI18nRequest;
import io.edifice.timeline.v1.SendNotificationRequest;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TimelineBrokerValidatorTest {

    private static RegisterNotificationRequest register(String type, String eventType, String template) {
        return new RegisterNotificationRequest(type, eventType, template, null, null, null, false);
    }

    private static SendNotificationRequest send(String name, List<String> recipients) {
        return new SendNotificationRequest(name, null, null, recipients, null, null, null, null, 0L,
                null, null, null, null, false, false);
    }

    @Test
    public void testRegister_TypeEventTypeAndTemplate_IsValid() {
        assertTrue(TimelineBrokerValidator.isValid(register("blog", "share", "tpl")));
    }

    @Test
    public void testRegister_MissingField_IsInvalid() {
        assertFalse(TimelineBrokerValidator.isValid(register(null, "share", "tpl")));
        assertFalse(TimelineBrokerValidator.isValid(register("blog", "", "tpl")));
        assertFalse(TimelineBrokerValidator.isValid(register("blog", "share", null)));
        assertFalse(TimelineBrokerValidator.isValid((RegisterNotificationRequest) null));
    }

    @Test
    public void testBatch_EmptyOrNull_IsInvalid() {
        assertFalse(TimelineBrokerValidator.isValid(new RegisterNotificationBatchRequest(null)));
        assertFalse(TimelineBrokerValidator.isValid(new RegisterNotificationBatchRequest(Collections.emptyList())));
        assertTrue(TimelineBrokerValidator.isValid(new RegisterNotificationBatchRequest(
                Collections.singletonList(register("blog", "share", "tpl")))));
    }

    @Test
    public void testSend_NameAndRecipients_IsValid() {
        assertTrue(TimelineBrokerValidator.isValid(send("blog.share", Collections.singletonList("u1"))));
    }

    @Test
    public void testSend_NoNameOrNoRecipient_IsInvalid() {
        assertFalse(TimelineBrokerValidator.isValid(send(null, Collections.singletonList("u1"))));
        assertFalse(TimelineBrokerValidator.isValid(send("blog.share", null)));
        assertFalse(TimelineBrokerValidator.isValid(send("blog.share", Collections.emptyList())));
    }

    @Test
    public void testI18n_ApplicationAndTranslations_IsValid() {
        final Map<String, Map<String, String>> translations =
                Collections.singletonMap("fr", Collections.singletonMap("k", "v"));
        assertTrue(TimelineBrokerValidator.isValid(new RegisterTimelineI18nRequest("blog", translations)));
        assertFalse(TimelineBrokerValidator.isValid(new RegisterTimelineI18nRequest("", translations)));
        assertFalse(TimelineBrokerValidator.isValid(new RegisterTimelineI18nRequest("blog", Collections.emptyMap())));
    }
}
