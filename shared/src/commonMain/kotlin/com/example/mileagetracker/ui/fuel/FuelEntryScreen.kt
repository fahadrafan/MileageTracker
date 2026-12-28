package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.ui.components.buttons.FGCancelButton
import com.example.mileagetracker.domain.fuel.FuelInput
import com.example.mileagetracker.data.preferences.AppSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.domain.attachment.AttachmentPolicy
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.ui.components.fields.RefuelDateField
import com.example.mileagetracker.ui.components.fields.FGDropdownField
import com.example.mileagetracker.ui.components.fields.FGOutlinedTextField
import com.example.mileagetracker.ui.components.screen.FGScreen
import com.example.mileagetracker.ui.components.topbar.FGTopBar
import com.example.mileagetracker.ui.components.section.AdditionalInputsSection
import com.example.mileagetracker.ui.components.section.FGSectionHeader
import com.example.mileagetracker.ui.components.dialogs.FGDialog
import com.example.mileagetracker.ui.components.dialogs.GapPlacementDialog
import com.example.mileagetracker.ui.components.buttons.FGPrimaryButton
import com.example.mileagetracker.ui.components.buttons.FGSecondaryButton
import com.example.mileagetracker.ui.components.fields.FGSwitch
import com.example.mileagetracker.ui.theme.tokens.FGSpacing
import com.example.mileagetracker.ui.theme.FGSuccess
import com.example.mileagetracker.utils.formatCurrency
import com.example.mileagetracker.utils.formatDecimal
import com.example.mileagetracker.utils.fuelUnitLabel

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun FuelEntryScreen(
    viewModel: FuelEntryViewModel,
    settings: AppSettings,
    vehicleId: Long,
    onEdit: () -> Unit = {},
    onSaved: (() -> Unit)? = null,
    paymentAppLauncher: PaymentAppLauncher? = null,
    onBack: () -> Unit
) {
    val mode = viewModel.mode
    val viewing = mode == FuelEntryMode.VIEW
    val isEditMode = mode == FuelEntryMode.EDIT
    val distanceUnit = viewModel.distanceUnit
    val fuelUnit = viewModel.fuelUnit
    val mileageUnit = settings.mileageUnit
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val leaveEntry = {
        if (uiState.pickerPending) viewModel.abandonPickerDraft()
        onBack()
    }
    BackHandler(enabled = uiState.pickerPending, onBack = leaveEntry)
    val currency = uiState.currency
    val currencySymbol = currency?.symbol ?: "Currency"
    val showUpiAction = mode.canOfferUpi(
        currency = currency,
        hasLauncher = paymentAppLauncher != null,
        featureEnabled = settings.upiAppLaunchEnabled
    )

    // The Activity Result registry can deliver a pending result immediately on registration.
    if (uiState.loadState == FuelEntryLoadState.UNAVAILABLE) {
        Box(
            Modifier.fillMaxSize().safeDrawingPadding().padding(FGSpacing.LG),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("This fuel entry is unavailable.")
                TextButton(onClick = leaveEntry) { Text("Back") }
            }
        }
        return
    }
    if (uiState.restoringPickerDraft || uiState.loadState == FuelEntryLoadState.LOADING) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val attachmentStore = viewModel.attachmentStore
    val attachmentPicker = if (viewing) null else rememberAttachmentPicker(
        attachmentStore = attachmentStore,
        onAttachmentStaged = viewModel::onAttachmentStaged,
        onError = viewModel::onAttachmentError,
        onProcessingStarted = viewModel::onAttachmentProcessingStarted,
        onProcessingFinished = viewModel::onAttachmentProcessingFinished,
        processingScope = viewModel.attachmentWorkScope,
        getPendingCameraFileName = { viewModel.pendingCameraFileName },
        onPickerLaunch = { viewModel.beginPicker(vehicleId, it) },
        onPickerFinished = viewModel::finishPicker,
        onRegisterCameraFileCleaner = { viewModel.onDiscardCameraFile = it }
    )
    var previewId by remember { mutableStateOf<String?>(null) }
    val attachments = uiState.attachments
    val startIndex = attachments.indexOfFirst { it.id == previewId }
    if (startIndex >= 0 && attachmentStore != null) {
        val previews = remember(attachments, attachmentStore) {
            attachments.map { item ->
                val path = if (item.isStaged) attachmentStore.stagedPath(item.fileName)
                    else attachmentStore.storedPath(item.fileName)
                AttachmentPreview(path, formatAttachmentSizeSubtitle(item))
            }
        }
        AttachmentPreviewDialog(
            images = previews,
            initialIndex = startIndex,
            onDismiss = { previewId = null },
            onRemove = if (viewing) null else ({ index ->
                attachments.getOrNull(index)?.let(viewModel::removeAttachment)
                previewId = null
            })
        )
    }

    LaunchedEffect(settings.upiAppLaunchEnabled) {
        viewModel.upiAppLaunchEnabled = settings.upiAppLaunchEnabled
    }

    LaunchedEffect(uiState.saveSuccessful) {
        if (uiState.saveSuccessful) {
            (onSaved ?: onBack)()
        }
    }

    uiState.saveWarning?.let { warning ->
        val removingImages = warning.kind == FuelEntryWarningKind.REMOVE_IMAGES
        val removal = removingImages || warning.kind == FuelEntryWarningKind.REMOVE_GAP
        AlertDialog(
            onDismissRequest = {
                viewModel.dismissSoftWarningDialog()
            },

            title = {
                Text(warning.title)
            },

            text = {
                Text(
                    warning.message,
                    color = if (removingImages) MaterialTheme.colorScheme.error else Color.Unspecified
                )
            },

            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.confirmSoftWarningSave(vehicleId, warning, paymentAppLauncher)
                    }
                ) {
                    Text(if (removal) "Remove and Update" else "Save Anyway")
                }
            },

            dismissButton = {
                if (removal) {
                    FGCancelButton(onClick = viewModel::dismissSoftWarningDialog)
                } else {
                    TextButton(onClick = viewModel::dismissSoftWarningDialog) { Text("Edit Entry") }
                }
            }
        )
    }

    uiState.anomalyReview?.let { review ->
        val first = review.candidates.firstOrNull()
        val message = if (review.candidates.size == 1 && first != null) {
            val actual = com.example.mileagetracker.utils.UnitConverter.mileageToDisplay(
                first.interval.mileageKmPerLitre,
                distanceUnit,
                fuelUnit,
                mileageUnit
            )
            val baseline = com.example.mileagetracker.utils.UnitConverter.mileageToDisplay(
                first.baselineMedianKmPerLitre,
                distanceUnit,
                fuelUnit,
                mileageUnit
            )
            "Calculated mileage (${formatDecimal(actual.value, 1)} ${actual.label}) differs significantly from your typical ${formatDecimal(baseline.value, 1)} ${baseline.label}. If refuelling history is missing before this entry, you can mark a refuelling gap."
        } else {
            "${review.candidates.size} calculated intervals differ significantly from your typical mileage. Review the entry or mark a refuelling gap if refuelling history is missing."
        }
        AlertDialog(
            onDismissRequest = viewModel::dismissAnomalyReview,
            title = { Text("Unusual Mileage") },
            text = { Text(message) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = viewModel::markRefuellingGapFromAnomaly) {
                        Text("Mark refuelling gap")
                    }
                    TextButton(onClick = { viewModel.continueSaveAfterAnomaly(vehicleId, paymentAppLauncher) }) {
                        Text("Continue anyway")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissAnomalyReview) {
                    Text("Review entry")
                }
            }
        )
    }

    uiState.gapPlacementReview?.let { review ->
        GapPlacementDialog(
            review = review,
            distanceUnit = distanceUnit,
            onCancel = viewModel::cancelGapPlacement,
            onConfirm = { viewModel.confirmGapPlacement(vehicleId, it, paymentAppLauncher) }
        )
    }

    if (uiState.showUpiConfirmation && paymentAppLauncher != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissUpiConfirmation,
            title = { Text("Save and Open UPI App?") },
            text = {
                Text(
                    "Your fuel entry will be saved first before opening a UPI app. " +
                        "Fuel Garage opens the app's home screen and cannot prefill the amount, " +
                        "open its scanner directly, or confirm payment."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.confirmSaveAndPayUsingUpi(vehicleId, paymentAppLauncher)
                    }
                ) {
                    Text("Save and Continue")
                }
            },
            dismissButton = {
                FGCancelButton(onClick = viewModel::dismissUpiConfirmation)
            }
        )
    }

    uiState.upiAppPicker?.let { picker ->
        if (paymentAppLauncher != null) {
            UpiAppPickerDialog(
                apps = picker.apps,
                onSelectApp = { app ->
                    viewModel.selectUpiApp(app, paymentAppLauncher)
                },
                onSkip = viewModel::skipUpiAppPicker
            )
        }
    }

    uiState.upiHandoffOutcome?.let { outcome ->
        AlertDialog(
            onDismissRequest = { },
            title = { Text(outcome.title) },
            text = { Text(outcome.message) },
            confirmButton = {
                TextButton(onClick = viewModel::acknowledgeUpiOutcome) {
                    Text("Done")
                }
            }
        )
    }

    uiState.chronologyError?.let { error ->
        FGDialog(
            onDismissRequest = { },
            title = "Cannot Save",
            message = error,
            confirmText = "OK",
            onConfirm = {
                viewModel.clearChronologyError()
            }
        )
    }

    Scaffold(
        topBar = {
            FGTopBar(
                title = when (mode) {
                    FuelEntryMode.ADD -> "Add Fuel"
                    FuelEntryMode.VIEW -> "Fuel Entry Details"
                    FuelEntryMode.EDIT -> "Edit Fuel Entry"
                },
                showBack = viewing,
                onBackClick = leaveEntry,
                actions = {
                    if (viewing) TextButton(onClick = onEdit) { Text("Edit") }
                }
            )
        }
    ) { padding ->

        FGScreen(
            contentPadding = padding
        ) {

            val distance = if (distanceUnit == DistanceUnit.MILES) "mi" else "km"
            if (viewing) {
                SavedFuelSummary(uiState, distance, fuelUnitLabel(fuelUnit))
            } else {
                FGSectionHeader(
                    title = "Refuel Details"
                )
                val odometerLabel = "Odometer ($distance)"
                val amountLabel = "Amount Paid ($currencySymbol)"
                val priceLabel = "Fuel Price ($currencySymbol/${fuelUnitLabel(fuelUnit)})"
                val quantityLabel = "Fuel Quantity (" + when (fuelUnit) {
                    FuelUnit.LITRES -> "Litres"
                    FuelUnit.GALLONS, FuelUnit.US_GALLONS -> "US Gallons"
                    FuelUnit.IMPERIAL_GALLONS -> "Imperial Gallons"
                } + ")"
                Column(Modifier.fillMaxWidth()) {
                    var odometerFocused by remember { mutableStateOf(false) }
                    FieldPair(
                        "Refill Date", uiState.refillDateText, odometerLabel, uiState.odometer,
                        calendar = true,
                        first = {
                            RefuelDateField(
                                label = "Refill Date",
                                compact = true,
                                value = uiState.refillDateText,
                                error = uiState.dateError,
                                onValueChange = viewModel::updateDateText,
                                onFocusLost = viewModel::onDateFocusLost,
                                onPicked = viewModel::setDateMillis
                            )
                        }
                    ) {
                        FuelValue(
                            odometerLabel, uiState.odometer, uiState.odometerError, uiState.odometerWarning,
                            FuelInput::odometer, viewModel::updateOdometer,
                            Modifier.onFocusChanged {
                                if (odometerFocused && !it.isFocused) viewModel.onOdometerFocusLost()
                                odometerFocused = it.isFocused
                            }
                        )
                    }
                    if (uiState.lastOdometer.isNotBlank()) {
                        val current = uiState.odometer.toDoubleOrNull()
                        val last = uiState.lastOdometer.toDoubleOrNull()
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = FGSpacing.SM, bottom = FGSpacing.XS),
                            verticalArrangement = Arrangement.spacedBy(FGSpacing.XS)
                        ) {
                            if (!odometerFocused && uiState.odometerError == null && uiState.odometerWarning == null &&
                                current != null && last != null && current > last
                            ) {
                                Text(
                                    "+${formatDecimal(current - last, 1)} $distance driven since last refuel",
                                    color = FGSuccess, style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(
                                "Last Reading: ${uiState.lastOdometer} $distance",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                FGSectionHeader(
                    title = "Fuel Details",
                    subtitle = "Enter any two values to calculate the third."
                )
                FieldPair(amountLabel, uiState.amountPaid, priceLabel, uiState.fuelPrice, first = {
                    FuelValue(
                        amountLabel, uiState.amountPaid, uiState.amountPaidError,
                        uiState.amountPaidWarning, FuelInput::amount, viewModel::updateAmountPaid
                    )
                }) {
                    FuelValue(
                        priceLabel, uiState.fuelPrice, uiState.fuelPriceError,
                        uiState.fuelPriceWarning, FuelInput::price, viewModel::updateFuelPrice
                    )
                }
                FuelValue(
                    quantityLabel, uiState.fuelQuantity, uiState.fuelQuantityError,
                    uiState.fuelQuantityWarning, FuelInput::quantity, viewModel::updateLitres
                )
                Row(
                    modifier = Modifier.clickable { viewModel.updateFullTank(!uiState.fullTank) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FGSwitch(checked = uiState.fullTank, onCheckedChange = viewModel::updateFullTank)
                    Spacer(Modifier.width(FGSpacing.MD))
                    Text("Full Tank", style = MaterialTheme.typography.bodyLarge)
                }
            }

            var reasonExpanded by remember { mutableStateOf(false) }
            val actionsRequester = remember { BringIntoViewRequester() }
            if (viewing && !uiState.hasRefuellingGap && uiState.attachments.isEmpty()) return@FGScreen
            AdditionalInputsSection(
                modifier = if (viewing) Modifier.bringIntoViewRequester(actionsRequester) else Modifier,
                expanded = uiState.isAdditionalInputsExpanded,
                onToggle = viewModel::toggleAdditionalInputs,
                onExpanded = { actionsRequester.bringIntoView() },
                hasPopulatedData = uiState.hasRefuellingGap ||
                    uiState.gapReason != null ||
                    uiState.gapNotes.isNotBlank() ||
                    uiState.attachments.isNotEmpty()
            ) {
                if (attachmentPicker?.isSupported == true || uiState.attachments.isNotEmpty()) {
                    ReceiptAttachmentsSection(
                        attachments = uiState.attachments,
                        pendingCount = uiState.pendingAttachmentCount,
                        errorMessage = uiState.attachmentError,
                        attachmentStore = attachmentStore,
                        canAddMore = attachmentPicker?.isSupported == true && !uiState.isSaving &&
                            !uiState.isProcessingAttachments &&
                            uiState.attachments.size < AttachmentPolicy.MAX_PER_ENTRY,
                        onCameraClick = { attachmentPicker?.launchCamera() },
                        onGalleryClick = {
                            val remaining = AttachmentPolicy.MAX_PER_ENTRY - uiState.attachments.size
                            attachmentPicker?.launchGallery(remaining)
                        },
                        onPreviewClick = { previewId = it.id },
                        onRemoveClick = if (viewing) null else viewModel::removeAttachment
                    )
                    if (!viewing || uiState.hasRefuellingGap) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = FGSpacing.XS))
                    }
                }

                if (viewing) {
                    if (uiState.hasRefuellingGap) {
                        SavedValue("Refuelling Gap", uiState.gapReason?.label() ?: "Yes", narrative = true)
                        if (uiState.gapNotes.isNotBlank()) SavedValue("Notes", uiState.gapNotes, narrative = true)
                    }
                    return@AdditionalInputsSection
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.updateHasRefuellingGap(!uiState.hasRefuellingGap)
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FGSwitch(
                        checked = uiState.hasRefuellingGap,
                        onCheckedChange = viewModel::updateHasRefuellingGap
                    )
                    Spacer(modifier = Modifier.width(FGSpacing.MD))
                    Column {
                        Text(
                            text = "Refuelling Gap",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "Missing refuelling occurred before this entry.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (uiState.hasRefuellingGap) {
                    FGDropdownField(
                        resetScrollOnSelection = true,
                        value = uiState.gapReason?.label() ?: "No reason selected",
                        expanded = reasonExpanded,
                        onExpandedChange = { reasonExpanded = it },
                        label = { Text("Reason (optional)") }
                    ) {
                        ExposedDropdownMenu(
                            expanded = reasonExpanded,
                            onDismissRequest = { reasonExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("No reason selected") },
                                onClick = {
                                    viewModel.updateGapReason(null)
                                    reasonExpanded = false
                                }
                            )
                            RefuellingGapReason.entries.forEach { reason ->
                                DropdownMenuItem(
                                    text = { Text(reason.label()) },
                                    onClick = {
                                        viewModel.updateGapReason(reason)
                                        reasonExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    FGOutlinedTextField(
                        value = uiState.gapNotes,
                        onValueChange = viewModel::updateGapNotes,
                        label = { Text("Notes (optional)") },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (viewing) return@FGScreen
            val actionsEnabled = !uiState.isSaving && !uiState.isProcessingAttachments
            val actionsModifier = Modifier.fillMaxWidth().bringIntoViewRequester(actionsRequester)
            if (showUpiAction) {
                Column(
                    modifier = actionsModifier,
                    verticalArrangement = Arrangement.spacedBy(FGSpacing.XS)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FGSpacing.SM)
                    ) {
                        FGSecondaryButton(
                            text = "Save",
                            enabled = actionsEnabled,
                            onClick = {
                                viewModel.saveFuel(vehicleId)
                            },
                            modifier = Modifier.weight(1f)
                        )

                        FGPrimaryButton(
                            text = "Save & UPI ↗",
                            enabled = actionsEnabled,
                            onClick = {
                                viewModel.requestSaveAndPayUsingUpi(
                                    vehicleId = vehicleId,
                                    hasLauncher = paymentAppLauncher != null
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .semantics {
                                    contentDescription = "Save and Open UPI App"
                                }
                        )
                    }

                    FGCancelButton(
                        onClick = leaveEntry,
                        enabled = !uiState.isSaving,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Row(
                    modifier = actionsModifier,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FGSecondaryButton(
                        text = if (isEditMode) "Discard" else "Cancel",
                        contentColor = MaterialTheme.colorScheme.error,
                        enabled = !uiState.isSaving,
                        onClick = leaveEntry,
                        modifier = Modifier.weight(1f)
                    )

                    FGPrimaryButton(
                        text = if (isEditMode) "Update" else "Save",
                        enabled = actionsEnabled,
                        onClick = {
                            viewModel.saveFuel(vehicleId)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private fun RefuellingGapReason.label(): String = when (this) {
    RefuellingGapReason.FORGOT_TO_RECORD -> "Forgot to record"
    RefuellingGapReason.VEHICLE_USED_BY_SOMEONE_ELSE -> "Vehicle used by someone else"
    RefuellingGapReason.SERVICING -> "Servicing"
    RefuellingGapReason.OTHER -> "Other"
}

@Composable
private fun ReceiptAttachmentsSection(
    attachments: List<AttachmentItemUi>,
    pendingCount: Int,
    errorMessage: String?,
    attachmentStore: com.example.mileagetracker.domain.attachment.AttachmentStore?,
    canAddMore: Boolean,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onPreviewClick: (AttachmentItemUi) -> Unit,
    onRemoveClick: ((AttachmentItemUi) -> Unit)?
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(FGSpacing.SM)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (onRemoveClick == null) "Attachments (${attachments.size})"
                    else "Attachments (${attachments.size}/${AttachmentPolicy.MAX_PER_ENTRY})",
                style = MaterialTheme.typography.bodyLarge
            )
            if (onRemoveClick != null) Text(
                text = "Add up to ${AttachmentPolicy.MAX_PER_ENTRY} images (receipts, odometer, etc.).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (onRemoveClick != null) Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FGSpacing.SM)
        ) {
            OutlinedButton(
                onClick = onCameraClick,
                enabled = canAddMore,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.AddAPhoto,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Camera")
            }
            OutlinedButton(
                onClick = onGalleryClick,
                enabled = canAddMore,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Gallery")
            }
        }

        if (attachments.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(FGSpacing.SM)
            ) {
                attachments.forEachIndexed { index, item ->
                    val path = if (item.isStaged) {
                        attachmentStore?.stagedPath(item.fileName)
                    } else {
                        attachmentStore?.storedPath(item.fileName)
                    }
                    Box(
                        modifier = Modifier.size(76.dp)
                    ) {
                        if (path != null) {
                            AttachmentThumbnail(
                                filePath = path,
                                contentDescription = "Attachment ${index + 1}",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPreviewClick(item) }
                            )
                        }
                        if (onRemoveClick != null) Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(3.dp)
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f))
                                .clickable { onRemoveClick(item) }
                                .semantics {
                                    contentDescription = "Remove attachment ${index + 1}"
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }

        if (pendingCount > 0) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FGSpacing.SM)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Text(
                    text = if (pendingCount == 1) {
                        "Processing 1 image..."
                    } else {
                        "Processing $pendingCount images..."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

private fun formatAttachmentSizeSubtitle(item: AttachmentItemUi): String {
    val stored = formatBytes(item.byteLength)
    val original = item.originalByteLength
    return if (original != null && original > item.byteLength) {
        "$stored (optimized from ${formatBytes(original)})"
    } else {
        stored
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${formatDecimal(kb, 0)} KB"
    val mb = kb / 1024.0
    return "${formatDecimal(mb, 2)} MiB"
}

// These strings are already in the selected units. Only change the decimal separator for display.
internal fun formatSavedReading(input: String, unit: String): String {
    val value = input.toDoubleOrNull()?.let { formatDecimal(it, 2) } ?: input
    return "$value $unit"
}

@Composable
private fun SavedFuelSummary(state: FuelEntryUiState, distance: String, volume: String) {
    val amount = state.amountPaid.toDoubleOrNull()?.let { formatCurrency(it, state.currency) } ?: state.amountPaid
    val price = state.fuelPrice.toDoubleOrNull()?.let { formatCurrency(it, state.currency) } ?: state.fuelPrice
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(FGSpacing.LG),
            verticalArrangement = Arrangement.spacedBy(FGSpacing.LG)
        ) {
            Text("Refuel Details", style = MaterialTheme.typography.titleMedium)
            SavedPair("Refill Date", state.refillDateText, "Odometer", formatSavedReading(state.odometer, distance))
            HorizontalDivider()
            Text("Fuel Details", style = MaterialTheme.typography.titleMedium)
            SavedPair("Amount Paid", amount, "Fuel Price", "$price/$volume")
            SavedPair("Fuel Quantity", formatSavedReading(state.fuelQuantity, volume), "Full Tank", if (state.fullTank) "Yes" else "No")
        }
    }
}

@Composable
private fun SavedPair(firstLabel: String, first: String, secondLabel: String, second: String) {
    val measure = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelLarge
    val valueStyle = MaterialTheme.typography.titleLarge
    val widest = maxOf(
        measure.measure(firstLabel, labelStyle).size.width,
        measure.measure(secondLabel, labelStyle).size.width,
        measure.measure(first, valueStyle).size.width,
        measure.measure(second, valueStyle).size.width
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (widest * 2 + with(androidx.compose.ui.platform.LocalDensity.current) { FGSpacing.MD.roundToPx() } <= constraints.maxWidth) {
            Row(horizontalArrangement = Arrangement.spacedBy(FGSpacing.MD)) {
                SavedValue(firstLabel, first, Modifier.weight(1f))
                SavedValue(secondLabel, second, Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(FGSpacing.MD)) {
                SavedValue(firstLabel, first)
                SavedValue(secondLabel, second)
            }
        }
    }
}

@Composable
private fun SavedValue(label: String, value: String, modifier: Modifier = Modifier, narrative: Boolean = false) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(FGSpacing.XS)
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = if (narrative) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun FuelValue(
    label: String,
    value: String,
    error: String?,
    warning: String?,
    accepts: (String) -> Boolean,
    update: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(Modifier.fillMaxWidth()) {
        FGOutlinedTextField(
            value = value,
            acceptsInput = accepts,
            onValueChange = update,
            isError = error != null,
            errorMessage = error,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(label) },
            modifier = modifier.fillMaxWidth()
        )
        if (error == null && warning != null) {
            Text(warning, color = Color(0xFFD97706), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// Keep both editors composed when width, font scale or the entered text changes.
@Composable
private fun FieldPair(
    firstLabel: String, firstValue: String,
    secondLabel: String, secondValue: String,
    calendar: Boolean = false,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit
) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodyLarge
    fun width(text: String) = measurer.measure(text, style, softWrap = false).size.width
    val floatingStyle = MaterialTheme.typography.bodySmall
    fun labelWidth(label: String, value: String) =
        if (value.isEmpty()) width(label) else measurer.measure(label, floatingStyle, softWrap = false).size.width
    val firstWidth = maxOf(labelWidth(firstLabel, firstValue), width(firstValue))
    val secondWidth = maxOf(labelWidth(secondLabel, secondValue), width(secondValue))
    val numericDateWidth = if (calendar) width("00/00/0000") else 0
    val slashDraftWidth = if (calendar) width("00/00") else 0
    Layout(content = {
        Column { first() }
        Column { second() }
    }) { children, constraints ->
        val gap = FGSpacing.SM.roundToPx()
        val available = constraints.maxWidth - gap
        val padding = 32.dp.roundToPx()
        // The slash button only appears for short drafts, never alongside a full date.
        val firstMin = padding + if (calendar) {
            maxOf(maxOf(firstWidth, numericDateWidth) + 40.dp.roundToPx(),
                slashDraftWidth + 88.dp.roundToPx())
        } else firstWidth
        val secondMin = padding + secondWidth
        val split = fieldPairSplit(available, firstMin, secondMin, calendar)
        val stacked = split == null
        val left = children[0].measure(Constraints.fixedWidth(split ?: constraints.maxWidth))
        val right = children[1].measure(Constraints.fixedWidth(
            if (split == null) constraints.maxWidth else available - split
        ))
        val height = if (stacked) left.height + gap + right.height else maxOf(left.height, right.height)
        layout(constraints.maxWidth, height) {
            left.placeRelative(0, 0)
            if (stacked) right.placeRelative(0, left.height + gap)
            else right.placeRelative(left.width + gap, 0)
        }
    }
}

// Only the date/odometer pair can trade space. Keep amount and price equally wide.
internal fun fieldPairSplit(available: Int, firstMin: Int, secondMin: Int, flexible: Boolean): Int? {
    if (firstMin + secondMin > available) return null
    val half = available / 2
    return if (flexible) half.coerceIn(firstMin, available - secondMin)
    else half.takeIf { it >= firstMin && available - it >= secondMin }
}
