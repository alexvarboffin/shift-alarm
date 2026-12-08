package com.walhalla.shiftalarm.feature.schedule

import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module

val scheduleModule = module {
    viewModel {
        ScheduleViewModel(
            repository = get(),
            widgetRefresher = get(),
            clock = get(),
            dateTicks = get(named("dateTicks")),
        )
    }
}
