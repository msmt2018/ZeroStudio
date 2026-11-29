/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.zerostudio.idea.tooling.impl.sync

import com.zerostudio.idea.tooling.api.IGradleProject
import com.zerostudio.idea.tooling.api.messages.InitializeProjectParams
import com.zerostudio.idea.tooling.impl.internal.GradleProjectImpl
import org.gradle.tooling.model.build.BuildEnvironment
import org.gradle.tooling.model.GradleProject
import org.gradle.tooling.model.gradle.GradleBuild

/**
 * Builds model for root Gradle project (represented with [IGradleProject].
 *
 * @author Akash Yadav
 */
class GradleProjectModelBuilder(initializationParams: InitializeProjectParams) :
    AbstractModelBuilder<GradleProject, IGradleProject>(initializationParams) {

  @Throws(ModelBuilderException::class)
  override fun build(param: GradleProject): IGradleProject {
    return GradleProjectImpl(param)
  }

  fun build(
      param: GradleProject,
      buildEnvironment: BuildEnvironment?,
      gradleBuild: GradleBuild?,
  ): IGradleProject {
    return GradleProjectImpl.from(param, buildEnvironment, gradleBuild)
  }
}
