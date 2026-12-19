package ru.fastfood.purchasing.domain;

public final class SupplyTransitions {

	private SupplyTransitions() {
	}

	public static boolean canSend(SupplyOrderStatus status) {
		return status == SupplyOrderStatus.DRAFT;
	}

	public static boolean canRespond(SupplyOrderStatus status) {
		return status == SupplyOrderStatus.SENT;
	}

	public static boolean canDispatch(SupplyOrderStatus orderStatus, DeliveryStatus deliveryStatus) {
		return orderStatus == SupplyOrderStatus.CONFIRMED && deliveryStatus == DeliveryStatus.EXPECTED;
	}

	public static boolean canArrive(DeliveryStatus deliveryStatus) {
		return deliveryStatus == DeliveryStatus.DISPATCHED;
	}

	public static boolean canCheck(DeliveryStatus deliveryStatus) {
		return deliveryStatus == DeliveryStatus.ARRIVED;
	}

	public static boolean canAccept(DeliveryStatus deliveryStatus, Boolean checkPassed) {
		return deliveryStatus == DeliveryStatus.CHECKED && Boolean.TRUE.equals(checkPassed);
	}

	public static boolean canReject(DeliveryStatus deliveryStatus, Boolean checkPassed) {
		return deliveryStatus == DeliveryStatus.CHECKED && Boolean.FALSE.equals(checkPassed);
	}

	public static boolean canRequestReturn(DeliveryStatus deliveryStatus) {
		return deliveryStatus == DeliveryStatus.REJECTED;
	}

	public static boolean canReturn(DeliveryStatus deliveryStatus) {
		return deliveryStatus == DeliveryStatus.RETURN_REQUESTED;
	}

	public static boolean canCancelOnSupplierReject(DeliveryStatus deliveryStatus) {
		return deliveryStatus == DeliveryStatus.EXPECTED;
	}
}
