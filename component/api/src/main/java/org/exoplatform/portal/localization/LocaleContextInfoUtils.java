/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2020 - 2025 Meeds Association contact@meeds.io
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301, USA.
 */
package org.exoplatform.portal.localization;

import java.util.*;

import jakarta.servlet.http.*;

import org.apache.commons.lang3.LocaleUtils;
import org.apache.commons.lang3.StringUtils;

import org.exoplatform.container.*;
import org.exoplatform.container.component.ComponentRequestLifecycle;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.portal.Constants;
import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.UserProfile;
import org.exoplatform.services.resources.*;

/**
 * This class is used to ease {@link LocaleContextInfo} object build
 */
public class LocaleContextInfoUtils {

  /**
   * Site property holding the languages a site offers, in order, as
   * comma-separated {@link LocaleContextInfo#getLocaleAsString(Locale)} names
   */
  public static final String       SITE_LANGUAGES_PROPERTY  = "languages";

  /**
   * Prefix of the cookie holding a visitor's language choice for a site,
   * followed by the site's id
   */
  public static final String       SITE_LOCALE_COOKIE_PREFIX = "SITE_LOCALE_";

  private static final String      LOCALE_COOKIE            = "LOCALE";

  private static final String      PREV_LOCALE_SESSION_ATTR = "org.gatein.LAST_LOCALE";

  private static final String      LOCALE_SESSION_ATTR      = "org.gatein.LOCALE";

  private static final Log         LOG                      = ExoLogger.getLogger(LocaleContextInfoUtils.class);

  private static final Set<Locale> SUPPORTED_LOCALES        = new HashSet<>();

  /**
   * Computes locale of currently authenticated user based on multiple
   * conditions switch implemented {@link LocalePolicy}: - User Profile Locale
   * (coming from User preferences) - Session Locale - Browser Locale - Cookie
   * Locale
   * 
   * @param request {@link HttpServletRequestWrapper}
   * @return {@link Locale} retrieved using {@link LocalePolicy}, else return
   *         default configured locale in {@link LocaleConfigService}
   */
  public static Locale computeLocale(HttpServletRequest request) {
    LocalePolicy localePolicy = ExoContainerContext.getService(LocalePolicy.class);
    LocaleContextInfo localeCtx = buildLocaleContextInfo(request);
    Set<Locale> supportedLocales = getSupportedLocales();
    Locale locale = localePolicy.determineLocale(localeCtx);
    boolean supported = supportedLocales.contains(locale);
    if (!supported && StringUtils.isNotBlank(locale.getCountry())) {
      locale = new Locale(locale.getLanguage());
      supported = supportedLocales.contains(locale);
    }
    if (!supported) {
      Locale defaultLocale = getDefaultLocale();
      LOG.warn("Unsupported locale returned by LocalePolicy: {}. Falling back to default configured local '{}'.",
               locale,
               defaultLocale);
      locale = defaultLocale;
    }
    return locale;
  }

  public static Locale getDefaultLocale() {
    LocaleConfigService localeConfigService = ExoContainerContext.getService(LocaleConfigService.class);
    return localeConfigService == null ? ResourceBundleService.DEFAULT_CROWDIN_LOCALE :
                                       localeConfigService.getDefaultLocaleConfig().getLocale();
  }

  /**
   * Helper method for setters invocation on {@link LocaleContextInfo} object
   * 
   * @param request
   * @return a built {@link LocaleContextInfo} object
   */
  public static LocaleContextInfo buildLocaleContextInfo(HttpServletRequest request) {
    LocaleContextInfo localeCtx = new LocaleContextInfo();
    // start with setting supported locales and and portal locale
    localeCtx.setSupportedLocales(getSupportedLocales());
    // check request nullability before proceeding
    if (request == null) {
      return localeCtx;
    }
    //
    String username = request.getRemoteUser();
    // get session locale
    Locale previousLocale = getPreviousLocale(request);
    Locale sessionLocale = previousLocale == null ? getSessionLocale(request) : previousLocale;
    localeCtx.setSessionLocale(sessionLocale);
    // continue setting localCtx with data fetched from request
    localeCtx.setUserProfileLocale(getUserPreferredLocale(username));
    localeCtx.setBrowserLocales(request.getLocales() == null ? null : Collections.list(request.getLocales()));
    localeCtx.setCookieLocales(getCookieLocales(request));
    localeCtx.setRemoteUser(username);
    return localeCtx;
  }

  /**
   * Helper method for setters invocation on {@link LocaleContextInfo} object
   * 
   * @param userId
   * @return a built {@link LocaleContextInfo} object
   */
  public static LocaleContextInfo buildLocaleContextInfo(String userId) {
    LocaleContextInfo localeCtx = new LocaleContextInfo();
    localeCtx.setSupportedLocales(getSupportedLocales());
    localeCtx.setUserProfileLocale(getUserPreferredLocale(userId));
    localeCtx.setRemoteUser(userId);
    return localeCtx;
  }

  /**
   * A language named by a request is used only when it is one of the
   * platform's configured languages
   *
   * @param language a language name, as <code>fr</code>, <code>pt-BR</code>
   *          or <code>pt_BR</code>, may be null
   * @return the configured Locale of that name, or null
   */
  public static Locale getConfiguredLocale(String language) {
    return getConfiguredLocale(language, getSupportedLocales());
  }

  /**
   * The one rule accepting a language name: it is the name of one of the
   * given configured languages
   *
   * @param language a language name, as <code>fr</code>, <code>pt-BR</code>
   *          or <code>pt_BR</code>, may be null
   * @param configuredLocales the platform's configured languages
   * @return the configured Locale of that name, or null
   */
  public static Locale getConfiguredLocale(String language, Collection<Locale> configuredLocales) {
    if (StringUtils.isBlank(language) || configuredLocales == null) {
      return null;
    }
    String localeName = language.trim().replace('_', '-');
    return configuredLocales.stream()
                            .filter(locale -> localeName.equals(LocaleContextInfo.getLocaleAsString(locale)))
                            .findFirst()
                            .orElse(null);
  }

  /**
   * Adds to the context what a site that rules its own languages decides with:
   * the languages it offers, its default one and the visitor's stored choice.
   * A site without the languages property leaves the context unchanged.
   *
   * @param localeCtx {@link LocaleContextInfo} to complete
   * @param site requested site, may be null
   * @param request current request, may be null
   */
  public static void setSiteLocales(LocaleContextInfo localeCtx, PortalConfig site, HttpServletRequest request) {
    if (site == null) {
      return;
    }
    List<Locale> siteLocales = getSiteLocales(site);
    if (siteLocales.isEmpty()) {
      return;
    }
    localeCtx.setSiteLocales(siteLocales);
    localeCtx.setPortalLocale(getSiteDefaultLocale(site, siteLocales));
    localeCtx.setSiteChoiceLocale(getSiteChoiceLocale(site, request));
    if (request != null && StringUtils.isBlank(request.getHeader("Accept-Language"))) {
      // A request that names no language gets the server's own from the
      // servlet container: it isn't a visitor's language
      localeCtx.setBrowserLocales(null);
    }
  }

  /**
   * @param site a site, may be null
   * @return the languages the site offers among the platform's ones, in the
   *         site's order; empty when the site has no languages rule
   */
  public static List<Locale> getSiteLocales(PortalConfig site) {
    String languages = site == null ? null : site.getProperty(SITE_LANGUAGES_PROPERTY);
    if (StringUtils.isBlank(languages)) {
      return Collections.emptyList();
    }
    Set<Locale> supportedLocales = getSupportedLocales();
    List<Locale> locales = new ArrayList<>();
    for (String language : StringUtils.split(languages, ',')) {
      Locale locale = LocaleContextInfo.getLocale(language.trim().replace('-', '_'));
      if (supportedLocales.contains(locale) && !locales.contains(locale)) {
        locales.add(locale);
      }
    }
    return locales;
  }

  /**
   * @param site a site, may be null
   * @param siteLocales the languages it offers, not empty
   * @return the site's own language (none when the site is null) when it is
   *         one of those it offers, else the first one it offers
   */
  public static Locale getSiteDefaultLocale(PortalConfig site, List<Locale> siteLocales) {
    String siteLanguage = site == null ? null : site.getLocale();
    Locale siteLocale = StringUtils.isBlank(siteLanguage) ? null : LocaleContextInfo.getLocale(siteLanguage.replace('-', '_'));
    return siteLocale != null && siteLocales.contains(siteLocale) ? siteLocale : siteLocales.get(0);
  }

  /**
   * @param site a site
   * @return the name of the cookie holding a visitor's language choice for
   *         this site
   */
  public static String getSiteLocaleCookieName(PortalConfig site) {
    return SITE_LOCALE_COOKIE_PREFIX + site.getId();
  }

  private static Locale getSiteChoiceLocale(PortalConfig site, HttpServletRequest request) {
    Cookie[] cookies = request == null ? null : request.getCookies();
    if (cookies == null) {
      return null;
    }
    String cookieName = getSiteLocaleCookieName(site);
    for (Cookie cookie : cookies) {
      if (cookieName.equals(cookie.getName()) && StringUtils.isNotBlank(cookie.getValue())) {
        return LocaleContextInfo.getLocale(cookie.getValue().trim().replace('-', '_'));
      }
    }
    return null;
  }

  /**
   * @param request
   * @return
   */
  public static List<Locale> getCookieLocales(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies != null) {
      for (Cookie cookie : cookies) {
        if (LOCALE_COOKIE.equals(cookie.getName())) {
          List<Locale> locales = new ArrayList<>();
          locales.add(LocaleContextInfo.getLocale(cookie.getValue()));
          return locales;
        }
      }
    }
    return Collections.emptyList();
  }

  /**
   * Get current session locale
   * 
   * @param request
   * @return
   */
  private static Locale getSessionLocale(HttpServletRequest request) {
    return getLocaleFromSession(request, LOCALE_SESSION_ATTR);
  }

  /**
   * Get previous session locale
   * 
   * @param request
   * @return
   */
  private static Locale getPreviousLocale(HttpServletRequest request) {
    return getLocaleFromSession(request, PREV_LOCALE_SESSION_ATTR);
  }

  /**
   * Helper method to retrieve supportedLocales from LocaleConfigService
   * 
   * @return supportedLocales
   */
  public static Set<Locale> getSupportedLocales() {
    if (SUPPORTED_LOCALES.isEmpty()) {
      LocaleConfigService localeConfigService = ExoContainerContext.getService(LocaleConfigService.class);
      if (localeConfigService != null) {
        for (LocaleConfig lc : localeConfigService.getLocalConfigs()) {
          SUPPORTED_LOCALES.add(lc.getLocale());
        }
      }
    }
    return SUPPORTED_LOCALES;
  }

  /**
   * Helper method to retrieve user locale from UserProfile
   * 
   * @param username
   * @return user locale
   */
  public static Locale getUserLocale(String username) {
    Locale locale = getUserPreferredLocale(username);
    return locale == null ? getDefaultLocale() : locale;
  }

  public static Locale getUserPreferredLocale(String username) {
    String lang = "";
    UserProfile profile = null;
    //
    if (username != null) {
      OrganizationService organizationService = ExoContainerContext.getCurrentContainer()
                                                                   .getComponentInstanceOfType(OrganizationService.class);
      // get user profile
      beginContext(organizationService);
      try {
        profile = organizationService.getUserProfileHandler().findUserProfileByName(username);
      } catch (Exception e) {
        LOG.debug(username + " profile not found ", e);
      } finally {
        endContext(organizationService);
      }
      // fetch profile lang
      if (profile != null) {
        lang = profile.getAttribute(Constants.USER_LANGUAGE);
      }
    }
    if (lang != null && lang.trim().length() > 0) {
      return LocaleUtils.toLocale(lang);
    } else {
      return null;
    }
  }

  /**
   * Get session locale
   * 
   * @param request
   * @param attrName
   * @return
   */
  private static Locale getLocaleFromSession(HttpServletRequest request, String attrName) {
    String lang = null;
    HttpSession session = request.getSession(false);
    if (session != null)
      lang = (String) session.getAttribute(attrName);
    return (lang != null) ? LocaleContextInfo.getLocale(lang) : null;
  }

  /**
   * Begin request life cycle for OrganizationService
   * 
   * @param orgService
   */
  private static void beginContext(OrganizationService orgService) {
    if (orgService instanceof ComponentRequestLifecycle) {
      RequestLifeCycle.begin((ComponentRequestLifecycle) orgService);
    }
  }

  /**
   * End RequestLifeCycle for OrganizationService
   * 
   * @param orgService
   */
  private static void endContext(OrganizationService orgService) {
    if (orgService instanceof ComponentRequestLifecycle) {
      RequestLifeCycle.end();
    }
  }

}
