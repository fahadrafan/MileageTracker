package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.domain.fuel.FuelInput
import com.example.mileagetracker.data.preferences.AppSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.example.mileagetracker.domain.payment.UpiPaymentEligibility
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
import com.example.mileagetracker.utils.formatDecimal
import com.example.mileagetracker.utils.fuelUnitLabel

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun FuelEntryScreen(
    viewModel: FuelEntryViewModel,
    settings: AppSettings,
    vehicleId: Long,
    isEditMode: Boolean = false,
    paymentAppLauncher: PaymentAppLauncher? = null,
    onBack: () -> Unit
) {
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
    val showUpiAction = UpiPaymentEligibility.isEligible(
        currency = currency,
        isEditMode = isEditMode,
        hasLauncher = paymentAppLauncher != null,
        featureEnabled = settings.upiAppLaunchEnabled
    )

    // The Activity Result registry can deliver a pending result immediately on registration.
    if (uiState.restoringPickerDraft) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val attachmentStore = viewModel.attachmentStore
    val attachmentPicker = rememberAttachmentPicker(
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
    var previewingAttachment by remember { mutableStateOf<AttachmentItemUi?>(null) }

    previewingAttachment?.let { item ->
        val path = if (item.isStaged) {
            attachmentStore?.stagedPath(item.fileName)
        } else {
            attachmentStore?.storedPath(item.fileName)
        }
        if (path != null) {
            val sizeText = formatAttachmentSizeSubtitle(item)
            AttachmentPreviewDialog(
                filePath = path,
                title = "Attachment",
                subtitle = sizeText,
                onDismiss = { previewingAttachment = null },
                onRemove = {
                    viewModel.removeAttachment(item)
                    previewingAttachment = null
                }
            )
        }
    }

    LaunchedEffect(settings.upiAppLaunchEnabled) {
        viewModel.upiAppLaunchEnabled = settings.upiAppLaunchEnabled
    }

    LaunchedEffect(uiState.saveSuccessful) {
        if (uiState.saveSuccessful) {
            onBack()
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
                TextButton(
                    onClick = {
                        viewModel.dismissSoftWarningDialog()
                    }
                ) {
                    Text(if (removal) "Cancel" else "Edit Entry")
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
                TextButton(onClick = viewModel::dismissUpiConfirmation) {
                    Text("Cancel")
                }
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
                title = if (!isEditMode) "Add Fuel" else "Edit Fuel Entry",
                onBackClick = leaveEntry
            )
        }
    ) { padding ->

        FGScreen(
            contentPadding = padding
        ) {

            FGSectionHeader(
                title = "Refuel Details"
            )
            RefuelDateField(
                label = "Refill Date",
                value = uiState.refillDateText,
                error = uiState.dateError,
                onValueChange = viewModel::updateDateText,
                onFocusLost = viewModel::onDateFocusLost,
                onPicked = viewModel::setDateMillis
            )

            var isOdometerFocused by remember { mutableStateOf(false) }

            FGOutlinedTextField(
                value = uiState.odometer,
                acceptsInput = FuelInput::odometer,
                onValueChange = { viewModel.updateOdometer(it) },
                isError = uiState.odometerError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = {
                    Text(
                        "Odometer Reading (${
                            if (distanceUnit == DistanceUnit.MILES) "mi"
                            else "km"
                        })"
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        isOdometerFocused = it.isFocused
                        if (!it.isFocused) {
                            viewModel.onOdometerFocusLost()
                        }
                    }

            )
            uiState.odometerError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (uiState.odometerError == null && uiState.odometerWarning != null) {
                Text(
                    text = uiState.odometerWarning!!,
                    color = Color(0xFFD97706),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            val currentOdometer = uiState.odometer.toDoubleOrNull()
            val lastOdometer = uiState.lastOdometer.toDoubleOrNull()

            if (uiState.odometerError == null &&
                uiState.odometerWarning == null &&
                !isOdometerFocused &&
                currentOdometer != null &&
                lastOdometer != null &&
                currentOdometer > lastOdometer
            ) {
                val diff = formatDecimal(currentOdometer - lastOdometer, 1)
                val unitStr = if (distanceUnit == DistanceUnit.MILES) "mi" else "km"
                Text(
                    text = "+$diff $unitStr drove since last refuel",
                    color = FGSuccess,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (uiState.lastOdometer.isNotBlank()) {
                Text(
                    text =
                        "Last Reading: ${uiState.lastOdometer} ${
                            if (distanceUnit == DistanceUnit.MILES) "mi" else "km"
                        }",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            FGSectionHeader(
                title = "Fuel Details",
                subtitle = "Enter any two values to calculate the third."
            )

            FGOutlinedTextField(
                value = uiState.amountPaid,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType =
                            KeyboardType.Decimal
                    ),
                acceptsInput = FuelInput::amount,
                onValueChange = { viewModel.updateAmountPaid(it) },
                isError = uiState.amountPaidError != null,
                label = { Text("Amount Paid ($currencySymbol)") },
                modifier = Modifier.fillMaxWidth()
            )
            uiState.amountPaidError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (uiState.amountPaidError == null && uiState.amountPaidWarning != null) {
                Text(
                    text = uiState.amountPaidWarning!!,
                    color = Color(0xFFD97706),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            FGOutlinedTextField(
                value = uiState.fuelPrice,
                acceptsInput = FuelInput::price,
                onValueChange = { viewModel.updateFuelPrice(it) },
                isError = uiState.fuelPriceError != null,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType =
                            KeyboardType.Decimal
                    ),
                label = {
                    Text(
                        "Fuel Price ($currencySymbol/${
                            fuelUnitLabel(fuelUnit)
                        })"
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            uiState.fuelPriceError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (uiState.fuelPriceError == null && uiState.fuelPriceWarning != null) {
                Text(
                    text = uiState.fuelPriceWarning!!,
                    color = Color(0xFFD97706),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            FGOutlinedTextField(
                value = uiState.fuelQuantity,
                acceptsInput = FuelInput::quantity,
                onValueChange = { viewModel.updateLitres(it) },
                isError = uiState.fuelQuantityError != null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal
                ),
                label = {
                    Text(
                        "Fuel Quantity (${
                            when (fuelUnit) {
                                FuelUnit.LITRES -> "Litres"
                                FuelUnit.GALLONS, FuelUnit.US_GALLONS -> "Gallons"
                                FuelUnit.IMPERIAL_GALLONS -> "Imperial Gallons"
                            }
                        })"
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            uiState.fuelQuantityError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (uiState.fuelQuantityError == null && uiState.fuelQuantityWarning != null) {
                Text(
                    text = uiState.fuelQuantityWarning!!,
                    color = Color(0xFFD97706),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Row(
                modifier = Modifier.clickable {
                    viewModel.updateFullTank(!uiState.fullTank)
                },
                verticalAlignment = Alignment.CenterVertically
            ) {

                FGSwitch(
                    checked = uiState.fullTank,
                    onCheckedChange = {
                        viewModel.updateFullTank(it)
                    }
                )

                Spacer(modifier = Modifier.width(FGSpacing.MD))

                Text(
                    text = "Full Tank",
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            var reasonExpanded by remember { mutableStateOf(false) }
            val actionsRequester = remember { BringIntoViewRequester() }
            AdditionalInputsSection(
                expanded = uiState.isAdditionalInputsExpanded,
                onToggle = viewModel::toggleAdditionalInputs,
                onExpanded = { actionsRequester.bringIntoView() },
                hasPopulatedData = uiState.hasRefuellingGap ||
                    uiState.gapReason != null ||
                    uiState.gapNotes.isNotBlank() ||
                    uiState.attachments.isNotEmpty()
            ) {
                if (attachmentPicker.isSupported || uiState.attachments.isNotEmpty()) {
                    ReceiptAttachmentsSection(
                        attachments = uiState.attachments,
                        pendingCount = uiState.pendingAttachmentCount,
                        errorMessage = uiState.attachmentError,
                        attachmentStore = attachmentStore,
                        canAddMore = attachmentPicker.isSupported && !uiState.isSaving &&
                            !uiState.isProcessingAttachments &&
                            uiState.attachments.size < AttachmentPolicy.MAX_PER_ENTRY,
                        onCameraClick = attachmentPicker::launchCamera,
                        onGalleryClick = {
                            val remaining = AttachmentPolicy.MAX_PER_ENTRY - uiState.attachments.size
                            attachmentPicker.launchGallery(remaining)
                        },
                        onPreviewClick = { previewingAttachment = it },
                        onRemoveClick = viewModel::removeAttachment
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = FGSpacing.XS))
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

                    TextButton(
                        onClick = leaveEntry,
                        enabled = !uiState.isSaving,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Cancel")
                    }
                }
            } else {
                Row(
                    modifier = actionsModifier,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FGSecondaryButton(
                        text = if (isEditMode) "Discard" else "Cancel",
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
    onRemoveClick: (AttachmentItemUi) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(FGSpacing.SM)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Attachments (${attachments.size}/${AttachmentPolicy.MAX_PER_ENTRY})",
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = "Add up to ${AttachmentPolicy.MAX_PER_ENTRY} images (receipts, odometer, etc.).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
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
                        Box(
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
