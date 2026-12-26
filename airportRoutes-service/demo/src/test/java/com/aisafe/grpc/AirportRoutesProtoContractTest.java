package com.aisafe.grpc;

import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.Descriptors.MethodDescriptor;
import com.google.protobuf.Descriptors.ServiceDescriptor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** O contrato gRPC partilhado com os clientes: mudar um nome, número ou tipo de campo quebra os stubs deles. */
class AirportRoutesProtoContractTest {

    private static List<String> fields(Descriptor message) {
        return message.getFields().stream()
                .map((FieldDescriptor f) -> f.getNumber() + ":" + f.getName() + ":" + f.getType().name().toLowerCase())
                .toList();
    }

    @Test
    void servicoERpcs() {
        ServiceDescriptor service = AirportRoutesProto.getDescriptor().findServiceByName("AirportRoutesGrpcService");
        assertEquals("aisafe.airportroutes.v1.AirportRoutesGrpcService", service.getFullName());
        assertEquals(List.of("GetRouteDetails", "CheckAirportOperational"),
                service.getMethods().stream().map(MethodDescriptor::getName).toList());
        assertEquals("aisafe.airportroutes.v1.AirportRoutesGrpcService/GetRouteDetails",
                AirportRoutesGrpcServiceGrpc.getGetRouteDetailsMethod().getFullMethodName());
    }

    @Test
    void camposDasMensagens() {
        assertEquals(List.of("1:route_id:int64"), fields(RouteRequest.getDescriptor()));
        assertEquals(List.of("1:route_id:int64", "2:origin_iata:string", "3:destination_iata:string",
                "4:status:string", "5:distance_km:double", "6:estimated_flight_time_minutes:int32",
                "7:origin_certification_category:string", "8:destination_certification_category:string"),
                fields(RouteDetailsResponse.getDescriptor()));
        assertEquals(List.of("1:iata_code:string"), fields(AirportRequest.getDescriptor()));
        assertEquals(List.of("1:iata_code:string", "2:status:string", "3:timezone:string",
                "4:certification_category:string", "5:hourly_slot_capacity:int32",
                "6:curfew_start_local:string", "7:curfew_end_local:string"),
                fields(AirportStatusResponse.getDescriptor()));
    }
}
