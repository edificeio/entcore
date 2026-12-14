package org.entcore.timeline.controllers;

import fr.wseduc.webutils.template.TemplateProcessor;
import io.vertx.core.json.JsonObject;
import org.entcore.common.http.request.JsonHttpServerRequest;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Pins how the {@code i18n} lambda renders notification templates: a translation is itself a Mustache
 * template, rendered against the notification params, so a sentence can hold its params in one key
 * instead of being split around them. Example taken from the moderation {@code report-created} notification.
 */
public class TimelineLambdaTest {

	/** Params are HTML-escaped in both compilers: '=' of the URI becomes '&#x3D;', decoded back by browsers */
	private static final String EXPECTED_SENTENCE = "Un(e) <a href=\"https://ent.example.org/admin/s1/alertes/contenus?case&#x3D;c1\">Message</a>"
			+ " a été signalé(e) par Jane DOE (Enseignant) pour un motif de type Harcèlement.";

	private final TemplateProcessor processor = new TemplateProcessor();
	private final Map<String, String> eventsI18n = new HashMap<>();
	private final Map<String, JsonObject> lazyEventsI18n = new HashMap<>();
	private JsonHttpServerRequest request;
	private JsonObject params;

	@Before
	public void setUp() {
		request = new JsonHttpServerRequest(new JsonObject().put("headers", new JsonObject()
				.put("Accept-Language", "fr")
				.put("X-Forwarded-Proto", "https")
				.put("X-Forwarded-Host", "ent.example.org")));
		params = new JsonObject()
				.put("resourceUri", "/admin/s1/alertes/contenus?case=c1")
				.put("type", "conversation")
				.put("category", "HARASSMENT")
				.put("authorDisplayName", "Jane DOE")
				.put("authorProfile", "Teacher");
	}

	@Test
	public void rendersTheCurrentSplitTemplate() {
		registerTranslations(baseTranslations()
				.put("moderation.case.created.1", "Un(e)")
				.put("moderation.case.created.2", "a été signalé(e) par")
				.put("moderation.case.created.3", "pour un motif de type"));
		final String template = "{{#i18n}}moderation.case.created.1{{/i18n}} <a href=\"{{#host}}{{resourceUri}}{{/host}}\">"
				+ "{{#i18n}}moderation.type.{{type}}{{/i18n}}</a> {{#i18n}}moderation.case.created.2{{/i18n}} {{authorDisplayName}}"
				+ " ({{#i18n}}moderation.profile.{{authorProfile}}{{/i18n}}) {{#i18n}}moderation.case.created.3{{/i18n}}"
				+ " {{#i18n}}moderation.category.{{category}}{{/i18n}}.";

		assertEquals(EXPECTED_SENTENCE, render(template));
	}

	@Test
	public void rendersParamsAndNestedLambdasInsideOneTranslation() {
		registerTranslations(baseTranslations().put("moderation.case.created",
				"Un(e) <a href=\"{{#host}}{{resourceUri}}{{/host}}\">{{#i18n}}moderation.type.{{type}}{{/i18n}}</a>"
						+ " a été signalé(e) par {{authorDisplayName}} ({{#i18n}}moderation.profile.{{authorProfile}}{{/i18n}})"
						+ " pour un motif de type {{#i18n}}moderation.category.{{category}}{{/i18n}}."));

		assertEquals(EXPECTED_SENTENCE, render("{{#i18n}}moderation.case.created{{/i18n}}"));
	}

	@Test
	public void escapesHtmlOfAParamRenderedInsideATranslation() {
		registerTranslations(new JsonObject().put("moderation.reported.by", "Signalé par {{authorDisplayName}}"));
		params.put("authorDisplayName", "<b>Jane</b>");

		assertEquals("Signalé par &lt;b&gt;Jane&lt;/b&gt;", render("{{#i18n}}moderation.reported.by{{/i18n}}"));
	}

	@Test
	public void failsTheWholeRenderingWhenAParamOfATranslationIsMissing() {
		registerTranslations(new JsonObject().put("moderation.reported.by", "Signalé par {{authorDisplayName}}"));
		params.remove("authorDisplayName");

		assertNull(render("{{#i18n}}moderation.reported.by{{/i18n}}"));
	}

	@Test
	public void rendersEmptyWhenAParamOfTheTemplateIsMissing() {
		params.remove("authorDisplayName");

		assertEquals("Signalé par ", render("Signalé par {{authorDisplayName}}"));
	}

	private JsonObject baseTranslations() {
		return new JsonObject()
				.put("moderation.type.conversation", "Message")
				.put("moderation.profile.Teacher", "Enseignant")
				.put("moderation.category.HARASSMENT", "Harcèlement");
	}

	private void registerTranslations(JsonObject translations) {
		eventsI18n.put("fr", translations.encode());
	}

	/** Renders like the timeline does: notification params as root context, timeline lambdas added */
	private String render(String template) {
		final AtomicReference<String> result = new AtomicReference<>();
		processor.processTemplate(template, params, TimelineLambda.getLambdas(request, eventsI18n, lazyEventsI18n), result::set);
		return result.get();
	}
}
