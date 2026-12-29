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
package org.exoplatform.portal.mop.user;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.function.Function;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.utils.ExpressionUtil;
import org.exoplatform.commons.utils.HTMLEntityEncoder;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.portal.mop.Visibility;
import org.exoplatform.portal.mop.navigation.NodeContext;
import org.exoplatform.portal.mop.navigation.NodeState;
import org.exoplatform.portal.mop.page.PageKey;
import org.exoplatform.portal.mop.storage.DescriptionStorage;
import org.exoplatform.services.resources.LocaleConfig;
import org.exoplatform.services.resources.LocaleConfigService;
import org.exoplatform.services.resources.ResourceBundleService;

import org.gatein.common.util.EmptyResourceBundle;

/**
 * A navigation node as seen by a user.
 *
 */
public class UserNode {

  /** . */
  final UserNodeContext       owner;

  /** . */
  final NodeContext<UserNode> context;

  /** . */
  String                      uri;

  /** . */
  String                      cachedResolvedLabel;

  UserNode(UserNodeContext owner, NodeContext<UserNode> context) {
    this.owner = owner;
    this.context = context;
    this.uri = null;
  }

  public UserNavigation getNavigation() {
    return owner.navigation;
  }

  public String getId() {
    return context.getId();
  }

  public UserNode filter() {
    owner.filter(this);
    return this;
  }

  public String getName() {
    return context.getName();
  }

  public void setName(String name) {
    context.setName(name);

    //
    this.uri = null;
  }

  public String getURI() {
    if (uri == null) {
      uri = buildURI().toString();
    }
    return uri;
  }

  private StringBuilder buildURI() {
    UserNode parent = context.getParentNode();
    if (parent != null) {
      StringBuilder builder = parent.buildURI();
      if (builder.length() > 0) {
        builder.append('/');
      }
      return builder.append(context.getName());
    } else {
      return new StringBuilder();
    }
  }

  public String getLabel() {
    return context.getState().getLabel();
  }

  public void setLabel(String label) {
    context.setState(new NodeState.Builder(context.getState()).label(label).build());
  }

  public String getIcon() {
    return context.getState().getIcon();
  }

  public void setIcon(String icon) {
    context.setState(new NodeState.Builder(context.getState()).icon(icon).build());
  }

  public String getIconColor() {
    return context.getState().getIconColor();
  }

  public void setIconColor(String iconColor) {
    context.setState(new NodeState.Builder(context.getState()).iconColor(iconColor).build());
  }

  public long getStartPublicationTime() {
    return context.getState().getStartPublicationTime();
  }

  public void setStartPublicationTime(long startPublicationTime) {
    context.setState(new NodeState.Builder(context.getState()).startPublicationTime(startPublicationTime).build());
  }

  public long getEndPublicationTime() {
    return context.getState().getEndPublicationTime();
  }

  public void setEndPublicationTime(long endPublicationTime) {
    context.setState(new NodeState.Builder(context.getState()).endPublicationTime(endPublicationTime).build());
  }

  public Visibility getVisibility() {
    return context.getState().getVisibility();
  }

  public void setVisibility(Visibility visibility) {
    context.setState(new NodeState.Builder(context.getState()).visibility(visibility).build());
  }

  public PageKey getPageRef() {
    return context.getState().getPageRef();
  }

  public void setPageRef(PageKey pageRef) {
    context.setState(new NodeState.Builder(context.getState()).pageRef(pageRef).build());
  }
  public String getTarget() {
    return context.getState().getTarget();
  }

  public void setTarget(String target) {
    context.setState(new NodeState.Builder(context.getState()).target(target).build());
  }
  public long getUpdatedDate() {
    return context.getState().getUpdatedDate();
  }

  public void getUpdatedDate(long lastUpdatedDate) {
    context.setState(new NodeState.Builder(context.getState()).updatedDate(lastUpdatedDate).build());
  }

  public String getResolvedLabel() {
    if (cachedResolvedLabel != null) {
      return cachedResolvedLabel;
    }

    String resolvedLabel = context.getState().getLabel();

    //
    String id = context.getId();

    //
    Locale userLocale = owner.navigation.portal.getUserLocale();
    if (context.getState().getLabel() != null
        && ExpressionUtil.isResourceBindingExpression(context.getState().getLabel())) {
      ResourceBundle bundle = owner.navigation.getBundle();
      if (bundle == EmptyResourceBundle.INSTANCE) {
        ResourceBundleService resourceBundleService = ExoContainerContext.getService(ResourceBundleService.class);
        bundle = resourceBundleService.getResourceBundle(resourceBundleService.getSharedResourceBundleNames(), userLocale);
      }
      resolvedLabel = ExpressionUtil.getExpressionValue(bundle, context.getState().getLabel());
    } else if (id != null) {
      Locale portalLocale = owner.navigation.portal.getLocale();
      DescriptionStorage descriptionStorage = ExoContainerContext.getService(DescriptionStorage.class);
      org.exoplatform.portal.mop.State description = descriptionStorage.resolveDescription(id, portalLocale, userLocale);
      String name = description == null ? null : description.getName();
      if (name == null) {
        name = resolveStoredName(descriptionStorage, id, userLocale);
      }
      if (name != null) {
        resolvedLabel = name;
      }
    }

    //
    if (resolvedLabel == null) {
      resolvedLabel = getName();
    }

    //
    return resolvedLabel;
  }

  /**
   * @return the node's description in the user's language, else, as for its
   *         name, in the platform's default language, in English (each
   *         language read, then its base language) or in the first language,
   *         by tag, that stores one; null when none does
   */
  public String getResolvedDescription() {
    String id = context.getId();
    if (id == null) {
      return null;
    }
    DescriptionStorage descriptionStorage = ExoContainerContext.getService(DescriptionStorage.class);
    String description = resolveDescription(descriptionStorage, id, owner.navigation.portal.getUserLocale());
    return description == null ? resolveStoredText(descriptionStorage,
                                                   id,
                                                   owner.navigation.portal.getUserLocale(),
                                                   org.exoplatform.portal.mop.State::getDescription) :
                               description;
  }

  private String resolveStoredName(DescriptionStorage descriptionStorage, String id, Locale userLocale) {
    return resolveStoredText(descriptionStorage, id, userLocale, org.exoplatform.portal.mop.State::getName);
  }

  /**
   * A language may store a name and no description, or the reverse: the text
   * comes, as the left menu reads names, from the user's language, else from
   * the default language, else from English, each read then its base
   * language, else from the first language, by tag, that stores one; null
   * when none does
   */
  private String resolveStoredText(DescriptionStorage descriptionStorage,
                                   String id,
                                   Locale userLocale,
                                   Function<org.exoplatform.portal.mop.State, String> text) {
    Map<Locale, org.exoplatform.portal.mop.State> descriptions = descriptionStorage.getDescriptions(id);
    if (descriptions == null || descriptions.isEmpty()) {
      return null;
    }
    LocaleConfig defaultLocaleConfig = ExoContainerContext.getService(LocaleConfigService.class).getDefaultLocaleConfig();
    // each language is read, then its base language (ar for ar_OM) when the first stores no such text
    return Stream.concat(Stream.of(userLocale,
                                   defaultLocaleConfig == null ? null : defaultLocaleConfig.getLocale(),
                                   ResourceBundleService.DEFAULT_CROWDIN_LOCALE)
                               .filter(Objects::nonNull)
                               .flatMap(locale -> Stream.of(locale, new Locale(locale.getLanguage())))
                               .map(descriptions::get),
                         descriptions.entrySet()
                                     .stream()
                                     .sorted(Comparator.comparing(entry -> entry.getKey().toLanguageTag()))
                                     .map(Map.Entry::getValue))
                 .map(state -> state == null ? null : text.apply(state))
                 .filter(StringUtils::isNotBlank)
                 .findFirst()
                 .orElse(null);
  }

  private String resolveDescription(DescriptionStorage descriptionStorage, String id, Locale locale) {
    org.exoplatform.portal.mop.State state = locale == null ? null : descriptionStorage.resolveDescription(id, locale);
    return state == null || StringUtils.isBlank(state.getDescription()) ? null : state.getDescription();
  }

  public void setResolvedLabel(String label) {
    this.cachedResolvedLabel = label;
  }

  public String getEncodedResolvedLabel() {
    return HTMLEntityEncoder.getInstance().encode(getResolvedLabel());
  }

  public UserNode getParent() {
    return context.getParentNode();
  }

  /**
   * Returns true if the children relationship determined.
   *
   * @return ture if node has children
   */
  public boolean hasChildrenRelationship() {
    return context.isExpanded();
  }

  /**
   * Returns the number of children.
   *
   * @return the number of children
   */
  public int getChildrenCount() {
    return context.getNodeCount();
  }

  public int getChildrenSize() {
    return context.getNodeSize();
  }

  public Collection<UserNode> getChildren() {
    return context.isExpanded() ? context.getNodes() : Collections.<UserNode> emptyList();
  }

  /**
   * Returns a child by its name or null if the child does not exist or the
   * children relationship has not been loaded.
   *
   * @param childName the child name
   * @return the corresponding user node
   * @throws NullPointerException if the child name is null
   */
  public UserNode getChild(String childName) throws NullPointerException {
    if (context.isExpanded()) {
      return context.getNode(childName);
    } else {
      return null;
    }
  }

  /**
   * Returns a child by its index or null if the children relationship has not
   * been loaded.
   *
   * @param childIndex the child index
   * @return the corresponding user node
   * @throws IndexOutOfBoundsException if the children relationship is loaded
   *           and the index is outside of its bounds
   */
  public UserNode getChild(int childIndex) throws IndexOutOfBoundsException {
    if (context.isExpanded()) {
      return context.getNode(childIndex);
    } else {
      return null;
    }
  }

  public void addChild(UserNode child) {
    context.add(null, child.context);
    child.uri = null;
  }

  public void addChild(int index, UserNode child) {
    context.add(index, child.context);
    child.uri = null;
  }

  public UserNode addChild(String childName) {
    return context.add(null, childName).getNode();
  }

  public boolean removeChild(String childName) {
    return context.removeNode(childName);
  }

  // Keep this internal for now
  UserNode find(String nodeId) {
    return context.getDescendantNode(nodeId);
  }

  public String toString() {
    return toString(1);
  }

  public String toString(int depth) {
    return context.toString(depth, new StringBuilder("UserNode[")).append("]").toString();
  }
}
