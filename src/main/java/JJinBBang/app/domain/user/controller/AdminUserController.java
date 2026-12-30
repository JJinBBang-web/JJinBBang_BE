package JJinBBang.app.domain.user.controller;

import JJinBBang.app.domain.user.service.UsersService;
import JJinBBang.app.global.template.ResTemplate;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminUserController {

    private final UsersService usersService;

    @DeleteMapping("/deletedUsers/executeDeletion")
    public ResTemplate<?> executeUserDeletion() {
        usersService.forceDeleteExecute();
        return new ResTemplate<>(
                HttpStatus.OK,
                "탈퇴한 유저의 데이터 영구 삭제 완료",
                null
        );
    }
}
