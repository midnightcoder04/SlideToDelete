package app.slidetodelete.feature.smart

import androidx.annotation.StringRes
import app.slidetodelete.R
import app.slidetodelete.data.categories.PhotoCategory

@StringRes
fun PhotoCategory.titleRes(): Int = when (this) {
    PhotoCategory.DOCUMENTS -> R.string.category_documents_title
    PhotoCategory.FOOD -> R.string.category_food_title
    PhotoCategory.ANIMALS -> R.string.category_animals_title
    PhotoCategory.LANDSCAPES -> R.string.category_landscapes_title
    PhotoCategory.VEHICLES -> R.string.category_vehicles_title
    PhotoCategory.PEOPLE -> R.string.category_people_title
}

@StringRes
fun PhotoCategory.bodyRes(): Int = when (this) {
    PhotoCategory.DOCUMENTS -> R.string.category_documents_body
    PhotoCategory.FOOD -> R.string.category_food_body
    PhotoCategory.ANIMALS -> R.string.category_animals_body
    PhotoCategory.LANDSCAPES -> R.string.category_landscapes_body
    PhotoCategory.VEHICLES -> R.string.category_vehicles_body
    PhotoCategory.PEOPLE -> R.string.category_people_body
}
